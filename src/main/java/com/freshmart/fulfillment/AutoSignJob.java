package com.freshmart.fulfillment;

import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/**
 * 超时未取自提 → 自动签收（docs/01 §9：T+1 00:00 未取自动签收）。
 *
 * <p>为什么必须有：货已经放到自提点了，用户一直不来取，
 * 订单就永远停在"已到自提点"——结算挂起、售后时效也起算不了。
 * 生鲜的常规做法是"代收"：到点后第二天零点自动签收，钱照结、货算领走。
 *
 * <p>只处理**已过履约日**的订单，避免把还在路上的一起签了。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AutoSignJob {

    private static final int BATCH_LIMIT = 500;

    private final PickupService pickupService;
    private final DistributedLock lock;

    @Scheduled(cron = "0 0 0 * * ?")
    public void run() {
        LocalDate before = LocalDate.now().minusDays(1);
        int n = rescue(before);
        if (n > 0) {
            log.info("自提超时自动签收完成 {} 笔", n);
        }
    }

    /** 手动触发（演示/补跑用）；和定时任务共用一把锁，撞上了就直接跳过 */
    public int rescue(LocalDate before) {
        Integer n = lock.callOrSkip(JobLockKeys.autoSign(before), 2_000,
                () -> pickupService.autoSignExpired(before, BATCH_LIMIT));
        return n == null ? -1 : n;
    }
}
