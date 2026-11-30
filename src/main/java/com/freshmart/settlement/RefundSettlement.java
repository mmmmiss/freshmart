package com.freshmart.settlement;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.AfterSaleOrderPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.AfterSaleOrderMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 退款"落地"的三张表，必须在同一个事务里改。
 *
 * <p>为什么单独抽一个 bean：原来的写法是在 {@code RefundService.doExecute} 里
 * 渠道调成功后连续做三个 update（退款单 → 订单累计退款额 → 售后单），
 * 这个方法没有事务，进程在中间退出就会出现：
 * <ul>
 *   <li>退款单 SUCCESS，但订单 {@code refund_amount_cent} 没加上 → 对账永远差这一笔</li>
 *   <li>退款单还是 PROCESSING，而补偿任务只扫 INIT/FAILED → **这张单永远卡死**</li>
 * </ul>
 * 抽成独立 bean 而不是给 {@code doExecute} 加 {@code @Transactional}，
 * 是因为渠道调用不能包在事务里（长事务 + 外部 IO），而且自调用不会走代理。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefundSettlement {

    private final RefundRecordMapper refundMapper;
    private final SaleOrderMapper orderMapper;
    private final AfterSaleOrderMapper afterSaleMapper;

    /**
     * 渠道已退成功 → 本地三张表一起落。
     *
     * <p>条件更新 {@code PROCESSING → SUCCESS} 是幂等闸门：多个实例/重复执行只有一个能改到行，
     * 改不到就直接返回 false，绝不会重复累加订单的已退金额。
     *
     * @return true = 本次完成落地；false = 已经被别人落地过
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean markSuccess(RefundRecordPO r, String channelTradeNo) {
        int rows = refundMapper.update(null, Wrappers.<RefundRecordPO>lambdaUpdate()
                .set(RefundRecordPO::getStatus, "SUCCESS")
                .set(RefundRecordPO::getChannelTradeNo, channelTradeNo)
                .eq(RefundRecordPO::getId, r.getId())
                .eq(RefundRecordPO::getStatus, "PROCESSING"));
        if (rows == 0) {
            log.info("退款落地被跳过（已被其他实例处理）refundNo={}", r.getRefundNo());
            return false;
        }
        // 与退款单同一个事务：要么一起成功，要么一起回滚
        orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .setSql("refund_amount_cent = refund_amount_cent + " + r.getAmountCent())
                .eq(SaleOrderPO::getId, r.getOrderId()));
        if (r.getAfterSaleId() != null) {
            afterSaleMapper.update(null, Wrappers.<AfterSaleOrderPO>lambdaUpdate()
                    .set(AfterSaleOrderPO::getStatus, "DONE")
                    .eq(AfterSaleOrderPO::getId, r.getAfterSaleId()));
        }
        log.info("退款落地成功 refundNo={} amount={} txn={}", r.getRefundNo(), r.getAmountCent(), channelTradeNo);
        return true;
    }

    /** 渠道明确失败：PROCESSING → FAILED 并累加重试次数，下一轮补偿会再捡起来 */
    @Transactional(rollbackFor = Exception.class)
    public void markFailed(RefundRecordPO r) {
        refundMapper.update(null, Wrappers.<RefundRecordPO>lambdaUpdate()
                .set(RefundRecordPO::getStatus, "FAILED")
                .setSql("retry_count = retry_count + 1")
                .eq(RefundRecordPO::getId, r.getId())
                .eq(RefundRecordPO::getStatus, "PROCESSING"));
    }
}
