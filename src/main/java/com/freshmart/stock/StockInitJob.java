package com.freshmart.stock;

import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.trade.BusinessCalendar;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每日排产：给未来几天的履约日补库存行。
 *
 * <p>为什么必须有这一段：预售卖的是"未来的货"，而 {@code stock_sku} 是按
 * {@code (sales_date, sku_id)} 建的行。早期版本只在 V3 种子里给"建库当天+1/+2"两天灌了数据，
 * 于是**隔两天再打开系统，所有商品可售量都是 0，全站显示售罄**——真实项目里这叫"没排产"。
 *
 * <p>本类做三件事，都幂等：
 * <ul>
 *   <li>启动时补齐未来 3 天（解决"放两天没跑就售罄"）</li>
 *   <li>每天 00:05 补齐（跨天自动滚动）</li>
 *   <li>供运营台手动触发（{@code POST /api/admin/stock/init}）</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockInitJob implements ApplicationRunner {

    private final StockService stockService;
    private final BusinessCalendar calendar;
    private final DistributedLock lock;

    /** 默认每天每 SKU 的计划量；真实项目按销量预测生成，这里固定值够演示 */
    @Value("${business.default-daily-stock:50}")
    private int defaultDailyStock;

    /**
     * 启动就补货。
     * <p>用 {@link ApplicationRunner} 而不是 {@code ApplicationReadyEvent}：后者的监听器是
     * 排在同一线程上按顺序跑的，会排在"知识库灌向量"（约 6 秒）后面——用户在这个窗口里
     * 打开商城就是全站售罄。Runner 在 context 刷新完立刻执行，比 ReadyEvent 早得多。
     */
    @Override
    public void run(ApplicationArguments args) {
        ensureNextDays(3);
    }

    /** 每天 00:05 滚动补货 */
    @Scheduled(cron = "0 5 0 * * ?")
    public void daily() {
        ensureNextDays(3);
    }

    /**
     * 从当前可下单的履约日开始，连续补齐 days 天；返回每天新建的行数。
     *
     * <p>三处调用（启动、每天 00:05、运营台手动）都走这里，所以锁也放在这里：
     * 多实例同时启动时，只有拿到锁的那个补货，另一个直接跳过——
     * 库存行是全实例共享的，不需要人人都补一遍。
     */
    public Map<String, Integer> ensureNextDays(int days) {
        LocalDate start = calendar.salesDate();
        Map<String, Integer> result = lock.callOrSkip(JobLockKeys.stockInit(start), 2_000,
                () -> doEnsure(start, days));
        return result == null ? new LinkedHashMap<>() : result;
    }

    private Map<String, Integer> doEnsure(LocalDate start, int days) {
        Map<String, Integer> result = new LinkedHashMap<>();
        int total = 0;
        for (int i = 0; i < Math.max(days, 1); i++) {
            LocalDate date = start.plusDays(i);
            int created = stockService.ensureDailyStock(date, defaultDailyStock);
            result.put(date.toString(), created);
            total += created;
        }
        if (total > 0) {
            log.info("每日排产完成：{}", result);
        }
        return result;
    }
}
