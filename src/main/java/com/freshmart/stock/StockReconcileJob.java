package com.freshmart.stock;

import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Map;

/**
 * 每日库存对账（docs/01 §12）。
 *
 * <p>为什么放在 02:00：这一天要交付的货还没开始集单（03:00）和到货（08:00），
 * 这时候把"预占账本 / 订单账本 / 缓存"三本账对平，后面出问题才好定位。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockReconcileJob {

    private final StockReconcileService reconcileService;
    private final DistributedLock lock;

    @Scheduled(cron = "0 0 2 * * ?")
    public void run() {
        Map<String, Object> r = runFor(LocalDate.now());
        if (r != null) {
            log.info("每日库存对账 {}：{}", LocalDate.now(), r.get("message"));
        }
    }

    /** 定时任务和运营台手动触发共用同一把锁；返回 null 表示别的实例正在跑 */
    public Map<String, Object> runFor(LocalDate salesDate) {
        return lock.callOrSkip(JobLockKeys.stockReconcile(salesDate), 2_000,
                () -> reconcileService.reconcile(salesDate));
    }
}
