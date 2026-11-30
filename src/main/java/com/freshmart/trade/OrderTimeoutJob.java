package com.freshmart.trade;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.domain.po.IdempotentRecordPO;
import com.freshmart.domain.po.PaymentPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.IdempotentRecordMapper;
import com.freshmart.mapper.PaymentMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.pay.PayChannelClient;
import com.freshmart.pay.PayChannelClient.PayQueryResult;
import com.freshmart.trade.dto.PayCallbackDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时任务：超时关单（关单前先查单）+ 幂等记录清理。
 * <p>设计要点：
 * <ul>
 *   <li>整个任务不开大事务，每单一个独立事务（{@link OrderCloseService#closeOne}）</li>
 *   <li>关单前必须查渠道，防止把"已付款但回调丢了"的订单关掉</li>
 *   <li>查单失败不关单，下一轮再试——宁可晚关，不可误关</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderTimeoutJob {

    private static final int QUERY_BATCH_LIMIT = 50;

    private final SaleOrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final IdempotentRecordMapper idempotentRecordMapper;
    private final OrderCloseService orderCloseService;
    private final PaymentService paymentService;
    private final PayChannelClient payChannelClient;
    private final DistributedLock lock;

    /** 每 30 秒扫一次超时未支付订单；启动后 20 秒开始，避开启动期 */
    @Scheduled(fixedDelay = 30_000, initialDelay = 20_000)
    public void closeExpiredOrders() {
        int closed = doCloseExpired(200);
        if (closed > 0) {
            log.info("超时关单完成，处理 {} 笔", closed);
        }
    }

    /**
     * 供手动触发/测试用：返回本批关单数量；-1 表示别的实例正在跑（跳过）。
     * <p>注意：这里故意不加 @Transactional——每单的事务在 closeOne 里。
     * <p>为什么要锁：两个实例同时扫同一批超时单，会各自去查渠道、各自关单，
     * 关单是条件更新（status = PENDING_PAY），不会重复扣库存，但会把渠道查单额度浪费一倍。
     */
    public int doCloseExpired(int limit) {
        Integer closed = lock.callOrSkip(JobLockKeys.CLOSE_EXPIRED, 2_000,
                () -> doCloseExpiredNow(limit));
        return closed == null ? -1 : closed;
    }

    private int doCloseExpiredNow(int limit) {
        List<SaleOrderPO> expired = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getStatus, OrderStatus.PENDING_PAY)
                .lt(SaleOrderPO::getExpireTime, LocalDateTime.now())
                .orderByAsc(SaleOrderPO::getId)
                .last("limit " + limit));

        int closed = 0;
        int queryCount = 0;

        for (SaleOrderPO order : expired) {
            PaymentPO pay = findInitPayment(order.getId());

            // 有支付单且本批查询额度没用完 → 先问渠道
            if (pay != null && queryCount < QUERY_BATCH_LIMIT) {
                queryCount++;
                PayQueryResult result;
                try {
                    result = payChannelClient.query(pay.getPayNo());
                } catch (Exception e) {
                    log.error("查单异常，跳过关单 orderNo={} payNo={}", order.getOrderNo(), pay.getPayNo(), e);
                    continue;
                }

                if (result.isPaid()) {
                    // 回调丢了但钱到了：补一次回调，订单转 PAID，不关单
                    try {
                        paymentService.callback("QUERY", new PayCallbackDTO(pay.getPayNo(), result.tradeNo()));
                        log.info("查单补单成功 orderNo={} payNo={}", order.getOrderNo(), pay.getPayNo());
                    } catch (Exception e) {
                        log.error("查单补单失败，跳过 orderNo={}", order.getOrderNo(), e);
                    }
                    continue;
                }
                if (result.isUnknown()) {
                    // 渠道状态未知：不关单，下轮再查
                    continue;
                }
                // NOTPAY：确实没付，继续走关单
            }

            if (orderCloseService.closeOne(order)) {
                closed++;
            }
        }
        return closed;
    }

    private PaymentPO findInitPayment(Long orderId) {
        return paymentMapper.selectOne(Wrappers.<PaymentPO>lambdaQuery()
                .eq(PaymentPO::getOrderId, orderId)
                .eq(PaymentPO::getStatus, "INIT")
                .last("limit 1"));
    }

    /** 每天 03:30 清理过期的幂等记录，避免表无限增长 */
    @Scheduled(cron = "0 30 3 * * ?")
    public void cleanExpiredIdempotentRecords() {
        lock.tryRun(JobLockKeys.IDEMPOTENT_CLEANUP, 0, () -> {
            int deleted = idempotentRecordMapper.delete(Wrappers.<IdempotentRecordPO>lambdaQuery()
                    .lt(IdempotentRecordPO::getExpireAt, LocalDateTime.now()));
            log.info("清理过期幂等记录 {} 条", deleted);
        });
    }
}
