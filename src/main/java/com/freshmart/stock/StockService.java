package com.freshmart.stock;

import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.StockReserveLogPO;
import com.freshmart.domain.po.StockSkuPO;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.StockReserveLogMapper;
import com.freshmart.mapper.StockOpsMapper;
import com.freshmart.mapper.StockSkuMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

/**
 * 库存的 DB 侧：Redis 预占成功后，必须同步写 DB（reserved_qty + 流水），否则 Redis 一挂就丢账。
 * <p>顺序很重要：先 Redis（快速失败）→ 再 DB（事务内）→ 失败时反向补偿 Redis。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    private final StockOpsMapper stockOpsMapper;
    private final StockReserveLogMapper reserveLogMapper;
    private final StockSkuMapper stockSkuMapper;
    private final ProductSkuMapper skuMapper;
    private final StockRedisService stockRedis;

    /** "排产"：为某履约日补齐所有上架 SKU 的库存行；已存在的不动，返回新建行数 */
    public int ensureDailyStock(LocalDate salesDate, int planQty) {
        List<ProductSkuPO> skus = skuMapper.selectList(Wrappers.<ProductSkuPO>lambdaQuery()
                .eq(ProductSkuPO::getStatus, 1));
        if (skus.isEmpty()) {
            return 0;
        }
        Set<Long> exists = stockSkuMapper.selectList(Wrappers.<StockSkuPO>lambdaQuery()
                        .eq(StockSkuPO::getSalesDate, salesDate))
                .stream().map(StockSkuPO::getSkuId).collect(Collectors.toSet());

        int created = 0;
        for (ProductSkuPO sku : skus) {
            if (exists.contains(sku.getId())) {
                continue;
            }
            StockSkuPO po = new StockSkuPO();
            po.setSalesDate(salesDate);
            po.setSkuId(sku.getId());
            po.setPlanQty(planQty);
            po.setReservedQty(0);
            po.setInboundQty(0);
            po.setSortedQty(0);
            po.setSoldQty(0);
            try {
                stockSkuMapper.insert(po);
                // 关键：清掉 Redis 里的旧值。商品列表在库存行不存在时会 SETNX 0，
                // 不清的话 DB 补了数据、用户仍然看到"售罄"。
                stockRedis.evict(salesDate, sku.getId());
                created++;
            } catch (DuplicateKeyException e) {
                log.debug("库存行已被其他线程创建 date={} sku={}", salesDate, sku.getId());
            }
        }
        if (created > 0) {
            log.info("排产 {}：新建 {} 行库存（每 SKU {} 份）", salesDate, created, planQty);
        }
        return created;
    }

    /**
     * 预占落 DB（账本 + 流水）。
     *
     * <p>幂等键按**订单行**而不是按 SKU：一张订单允许同一个 SKU 出现两行
     * （用户一次下两份、或后续拆行），按 SKU 做键第二行会撞唯一键，下单直接失败。
     * 这个坑是端到端用例里"两行同 SKU"那条测出来的。
     */
    public void reserveInDb(LocalDate salesDate, Long skuId, int qty, Long orderId, String orderNo,
                            Long itemId) {
        int rows = stockOpsMapper.incrReserved(salesDate, skuId, qty);
        if (rows == 0) {
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH, "库存已被抢完，请刷新重试");
        }
        StockReserveLogPO logPO = new StockReserveLogPO();
        logPO.setSalesDate(salesDate);
        logPO.setSkuId(skuId);
        logPO.setOrderId(orderId);
        logPO.setChangeQty(qty);
        logPO.setChangeType("RESERVE");
        logPO.setIdemKey(orderNo + ":" + itemId + ":RESERVE");
        reserveLogMapper.insert(logPO);
    }

    /**
     * 释放预占（超时关单、取消订单）。
     *
     * <p><b>顺序必须是「先写唯一流水 → 再扣 reserved_qty → 最后（事务提交后）放 Redis」</b>。
     *
     * <p>早期版本是反的：先 {@code decrReserved}、再插流水、流水冲突就 catch 掉。
     * 并发重复释放（两个补偿任务、或关单与人工取消同时来）会先各扣一次 DB，
     * 其中一次插流水时才撞唯一键被吞——**DB 账本被扣穿，而 Redis 那边早就加回去了**，
     * 两头都漂移。流水表的 {@code uk_idem} 才是唯一可靠的幂等闸门，必须先抢它。
     *
     * <p>Redis 不能在这里放：本方法跑在调用方的事务里，事务回滚时 Redis 已经加回去就补不回来了。
     * 所以只做 DB 两步，由调用方在 {@code afterCommit} 里放缓存，见 {@code OrderCloseService}。
     *
     * <p>幂等键按**订单行**而不是按 SKU：一张订单拆行以后，同一个 SKU 会有两行
     * （比如「分到 1 件 + 缺 1 件」），按 SKU 做键会让第二行永远找不到自己的流水，
     * 少释放一次；按行做键才是"一行一次释放"。
     *
     * @return true = 本次真的释放了（DB 已扣、流水已写）；false = 重复释放或账本不平，调用方不要动 Redis
     */
    public boolean releaseInDb(LocalDate salesDate, Long skuId, int qty, Long orderId, String orderNo,
                               Long itemId) {
        StockReserveLogPO logPO = new StockReserveLogPO();
        logPO.setSalesDate(salesDate);
        logPO.setSkuId(skuId);
        logPO.setOrderId(orderId);
        logPO.setChangeQty(-qty);
        logPO.setChangeType("RELEASE");
        logPO.setIdemKey(orderNo + ":" + itemId + ":RELEASE");
        try {
            // 1) 幂等闸门：抢到这条流水，才说明"这次释放归我"
            reserveLogMapper.insert(logPO);
        } catch (DuplicateKeyException e) {
            log.info("重复释放已忽略 orderNo={} sku={}", orderNo, skuId);
            return false;
        }
        // 2) 再扣账本
        int rows = stockOpsMapper.decrReserved(salesDate, skuId, qty);
        if (rows == 0) {
            // 流水写进去了但账本扣不动：说明账本本身不平（例如被人改过），交给 02:00 的对账任务
            log.warn("释放库存失败：无可释放量（账本不平，已记流水待对账）orderNo={} sku={} qty={}",
                    orderNo, skuId, qty);
            return false;
        }
        return true;
    }
}
