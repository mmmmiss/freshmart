package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.mapper.SaleOrderItemMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 替换超时兜底：运营一直不处理"待替换"，用户的钱就一直挂着。
 *
 * <p>规则：{@code TO_SUBSTITUTE} 状态超过 {@code business.substitute-timeout-minutes}（默认 120 分钟）
 * 自动放弃替换，回落成「缺货 + 全额退款」。
 *
 * <p>为什么必须要有：替换是"人工确认"环节，人一忙就忘。
 * 对用户来说，钱既没退、货也没到，是最糟的状态；宁可自动退款，也不能无限等。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SubstituteTimeoutJob {

    private final SaleOrderItemMapper itemMapper;
    private final SubstituteService substituteService;
    private final DistributedLock lock;

    @Value("${business.substitute-timeout-minutes:120}")
    private int timeoutMinutes;

    /** 每 30 分钟扫一次 */
    @Scheduled(fixedDelay = 30 * 60 * 1000L, initialDelay = 60 * 1000L)
    public void expirePending() {
        int n = doExpire();
        if (n > 0) {
            log.info("替换超时自动放弃 {} 行（阈值 {} 分钟）", n, timeoutMinutes);
        }
    }

    /**
     * 手动触发（演示/运维用），返回处理行数；-1 表示别的实例正在跑。
     * 多实例必须互斥：同一行被两个实例同时放弃，会各插一张退款单，
     * 虽然幂等键挡住了重复，但会把日志和重试次数搅乱。
     */
    public int doExpire() {
        Integer done = lock.callOrSkip(JobLockKeys.SUBSTITUTE_EXPIRE, 2_000, this::doExpireNow);
        return done == null ? -1 : done;
    }

    private int doExpireNow() {
        LocalDateTime deadline = LocalDateTime.now().minusMinutes(timeoutMinutes);
        List<SaleOrderItemPO> stale = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getStatus, SubstituteService.PENDING)
                .lt(SaleOrderItemPO::getUpdatedAt, deadline));
        int done = 0;
        for (SaleOrderItemPO item : stale) {
            try {
                substituteService.giveUp(item.getId());
                done++;
            } catch (Exception e) {
                log.warn("替换超时处理失败 itemId={}: {}", item.getId(), e.getMessage());
            }
        }
        return done;
    }
}
