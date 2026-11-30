package com.freshmart.stock;

import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.mapper.StockOpsMapper;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * 库存预占（Redis + Lua）。
 * <p>为什么必须用 Lua：GET → 比较 → DECRBY 三步如果分开执行，
 * 并发下会出现"都读到 1，都扣成 -1"的超卖。Lua 在 Redis 单线程里原子执行，杜绝这个窗口。
 * <p>Redis 只做"卖得动/卖不动"的快速判断，DB 才是最终账本：
 * 每次预占成功后都会更新 stock_sku.reserved_qty 并写 stock_reserve_log。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockRedisService {

    private static final String KEY_PREFIX = "stock:";

    /** 返回值：-2 未初始化，-1 库存不足，>=0 剩余可售 */
    private static final DefaultRedisScript<Long> RESERVE_SCRIPT = new DefaultRedisScript<>("""
            local cur = redis.call('GET', KEYS[1])
            if not cur then return -2 end
            local qty = tonumber(ARGV[1])
            if tonumber(cur) < qty then return -1 end
            return redis.call('DECRBY', KEYS[1], qty)
            """, Long.class);

    private final StringRedisTemplate redis;
    private final StockOpsMapper stockOpsMapper;
    private final MeterRegistry meter;

    public static String key(LocalDate salesDate, Long skuId) {
        return KEY_PREFIX + salesDate + ":" + skuId;
    }

    /**
     * 预占；不足直接抛错，由调用方回滚已预占的部分。
     */
    public void reserve(LocalDate salesDate, Long skuId, int qty) {
        meter.counter("stock.reserve", "result", "attempt").increment();
        String key = key(salesDate, skuId);
        Long left = redis.execute(RESERVE_SCRIPT, List.of(key), String.valueOf(qty));

        if (left != null && left == -2L) {
            // 缓存没预热：从 DB 加载一次（plan_qty - reserved_qty）再重试
            initFromDb(salesDate, skuId);
            left = redis.execute(RESERVE_SCRIPT, List.of(key), String.valueOf(qty));
        }
        if (left == null) {
            meter.counter("stock.reserve", "result", "error").increment();
            throw new BizException(ResultCode.SYSTEM_ERROR, "库存预占失败");
        }
        if (left == -2L) {
            meter.counter("stock.reserve", "result", "not_open").increment();
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH, "该商品明日未开放预售");
        }
        if (left == -1L) {
            meter.counter("stock.reserve", "result", "sold_out").increment();
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH);
        }
        meter.counter("stock.reserve", "result", "success").increment();
        log.debug("预占成功 sku={} qty={} 剩余={}", skuId, qty, left);
    }

    /** 释放（下单失败补偿、超时关单） */
    public void release(LocalDate salesDate, Long skuId, int qty) {
        try {
            redis.opsForValue().increment(key(salesDate, skuId), qty);
        } catch (Exception e) {
            // 释放失败不能吞掉：留给对账任务按 DB 流水修正
            log.error("释放库存失败 salesDate={} sku={} qty={}", salesDate, skuId, qty, e);
        }
    }

    /** 从 DB 预热缓存，SETNX 避免并发覆盖 */
    public void initFromDb(LocalDate salesDate, Long skuId) {
        meter.counter("stock.cache", "result", "init_from_db").increment();
        Integer left = stockOpsMapper.selectAvailable(salesDate, skuId);
        int value = (left == null) ? 0 : Math.max(left, 0);
        Boolean ok = redis.opsForValue().setIfAbsent(key(salesDate, skuId), String.valueOf(value),
                Duration.ofDays(3));
        log.debug("预热库存 {} = {} setnx={}", key(salesDate, skuId), value, ok);
    }

    /**
     * 删掉某个 (履约日, SKU) 的缓存值，下次访问重新从 DB 预热。
     * <p>用在"排产补了库存行"之后：库存行不存在时这里会被 SETNX 成 0，
     * 不清掉的话 DB 已经有货、用户还是看到售罄。
     */
    public void evict(LocalDate salesDate, Long skuId) {
        try {
            redis.delete(key(salesDate, skuId));
        } catch (Exception e) {
            log.warn("清理库存缓存失败 salesDate={} sku={}: {}", salesDate, skuId, e.getMessage());
        }
    }

    /** 清掉某一整天的库存缓存（清空测试数据后用，避免缓存里还留着旧的剩余量） */
    public void evictDay(LocalDate salesDate) {
        String prefix = KEY_PREFIX + salesDate + ":";
        try {
            java.util.Set<String> keys = redis.keys(prefix + "*");
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        } catch (Exception e) {
            log.warn("按天清理库存缓存失败 salesDate={}: {}", salesDate, e.getMessage());
        }
    }

    /** 只读缓存，不存在就返回 null（不触发预热，对账任务用） */
    public Integer peek(LocalDate salesDate, Long skuId) {
        try {
            String v = redis.opsForValue().get(key(salesDate, skuId));
            return v == null ? null : Integer.valueOf(v);
        } catch (Exception e) {
            return null;
        }
    }

    /** 直接用 DB 的值覆盖缓存（对账发现漂移时用，比 evict 更直接） */
    public void resetTo(LocalDate salesDate, Long skuId, int value) {
        try {
            redis.opsForValue().set(key(salesDate, skuId), String.valueOf(Math.max(value, 0)),
                    Duration.ofDays(3));
        } catch (Exception e) {
            log.warn("回写库存缓存失败 salesDate={} sku={}: {}", salesDate, skuId, e.getMessage());
        }
    }

    /** 读当前可售（只用于展示，真下单以 reserve 的原子结果为准） */
    public Integer current(LocalDate salesDate, Long skuId) {
        String v = redis.opsForValue().get(key(salesDate, skuId));
        if (v == null) {
            initFromDb(salesDate, skuId);
            v = redis.opsForValue().get(key(salesDate, skuId));
        }
        return v == null ? 0 : Integer.valueOf(v);
    }
}
