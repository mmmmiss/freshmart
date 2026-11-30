package com.freshmart.trade;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.PaymentPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.PaymentMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.trade.dto.PayCallbackDTO;
import com.freshmart.trade.vo.PayCreateVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 支付：发起 + 回调。
 * <p>回调是外部系统打进来的，必须扛住：重复通知、乱序通知、金额不一致、
 * 订单已超时关闭。四件事都在这一个方法里处理。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {
    private static final String CHANNEL_MOCK = "MOCK";

    private final PaymentMapper paymentMapper;
    private final SaleOrderMapper orderMapper;
    private final OrderLogService orderLogService;
    private final RefundRecordMapper refundMapper;

    /** 发起支付：同一订单重复调用返回同一张支付单 */
    @Transactional
    public PayCreateVO create(Long userId, String orderNo) {
        // 加 FOR UPDATE：把「查支付单 → 没有就建一张」这段串行化。
        // 不加的话，连点两次支付 / 并发请求会各自查到"没有 INIT 单"，各插一行，
        // 一个订单挂两张支付单（历史上真的出过，payment 表没有唯一约束兜底）。
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo)
                .last("FOR UPDATE"));
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!OrderStatus.PENDING_PAY.equals(order.getStatus())) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL, "当前订单状态不可支付: " + order.getStatus());
        }
        if (order.getExpireTime() != null && order.getExpireTime().isBefore(LocalDateTime.now())) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL, "订单已超过支付时限");
        }

        PaymentPO pay = paymentMapper.selectOne(Wrappers.<PaymentPO>lambdaQuery()
                .eq(PaymentPO::getOrderId, order.getId())
                .eq(PaymentPO::getStatus, "INIT")
                .last("limit 1"));

        if (pay == null) {
            pay = new PaymentPO();
            pay.setPayNo(BizNoGenerator.next("PY"));
            pay.setOrderId(order.getId());
            pay.setChannel(CHANNEL_MOCK);
            pay.setAmountCent(order.getPayAmountCent());
            pay.setStatus("INIT");
            paymentMapper.insert(pay);
        }

        return PayCreateVO.builder()
                .payNo(pay.getPayNo())
                .orderNo(order.getOrderNo())
                .amountCent(pay.getAmountCent())
                .channel(pay.getChannel())
                .status(pay.getStatus())
                .payParams("mock://pay?payNo=" + pay.getPayNo())
                .expireTime(order.getExpireTime())
                .build();
    }

    /**
     * 支付回调（模拟渠道）。
     * <p>幂等：同一 trade_no 重复通知直接返回成功；订单已是 PAID 也直接返回。
     */
    @Transactional
    public void callback(String channel, PayCallbackDTO dto) {
        PaymentPO pay = paymentMapper.selectOne(Wrappers.<PaymentPO>lambdaQuery()
                .eq(PaymentPO::getPayNo, dto.getPayNo()));
        if (pay == null) {
            throw new BizException(ResultCode.NOT_FOUND, "支付单不存在");
        }
        if ("SUCCESS".equals(pay.getStatus())) {
            log.info("重复支付通知，直接返回 payNo={}", pay.getPayNo());
            return;
        }

        SaleOrderPO order = orderMapper.selectById(pay.getOrderId());
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }

        // 金额校验：渠道金额必须与下单金额一致，防止被篡改
        if (!order.getPayAmountCent().equals(pay.getAmountCent())) {
            log.error("支付金额不一致 orderNo={} 订单={} 支付={}", order.getOrderNo(),
                    order.getPayAmountCent(), pay.getAmountCent());
            throw new BizException(ResultCode.BIZ_ERROR, "支付金额不一致");
        }

        LocalDateTime now = LocalDateTime.now();

        try {
            int payRows = paymentMapper.update(null, Wrappers.<PaymentPO>lambdaUpdate()
                    .set(PaymentPO::getStatus, "SUCCESS")
                    .set(PaymentPO::getTradeNo, dto.getTradeNo())
                    .set(PaymentPO::getPaidAt, now)
                    .eq(PaymentPO::getId, pay.getId())
                    .eq(PaymentPO::getStatus, "INIT"));

            // 没抢到（已有并发回调把它改成功）：直接返回，绝不能继续往下走，
            // 否则会掉进"迟到支付"分支，给一张正常订单凭空生成退款单
            if (payRows == 0) {
                log.info("并发重复回调，已被其他请求处理 payNo={}", pay.getPayNo());
                return;
            }
        } catch (DuplicateKeyException e) {
            // trade_no 唯一索引：说明这个流水号已经被别的支付单用过（重复通知/伪造）
            log.warn("trade_no 重复 payNo={} tradeNo={}", dto.getPayNo(), dto.getTradeNo());
            return;
        }

        // 条件更新：只有仍处于待支付才能改成已支付，避免和超时关单并发
        int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .set(SaleOrderPO::getStatus, OrderStatus.PAID)
                .set(SaleOrderPO::getPayTime, now)
                .eq(SaleOrderPO::getId, order.getId())
                .eq(SaleOrderPO::getStatus, OrderStatus.PENDING_PAY));

        if (rows == 1) {
            orderLogService.record(order.getId(), OrderStatus.PENDING_PAY, OrderStatus.PAID,
                    "PAY_CALLBACK", "渠道=" + channel + " 流水=" + dto.getTradeNo());
            log.info("支付成功 orderNo={} payNo={}", order.getOrderNo(), pay.getPayNo());
            return;
        }

        // rows == 0：钱到了，但订单已经不在"待支付"了。
        // 两种情况都必须退款，但原因不同：
        //   1) CANCELLED            → 迟到支付（关单后才回调）
        //   2) PAID/其他已推进状态   → 重复支付（同一订单存在第二笔真实扣款）
        // 退款单以 (source_type, source_no) 唯一键兜底，重复插入会被数据库挡掉。
        String sourceType;
        String reason;
        switch (order.getStatus()) {
            case OrderStatus.CANCELLED -> {
                sourceType = "LATE_PAY";
                reason = "订单已关闭后收到支付";
            }
            case OrderStatus.PAID, OrderStatus.SORTING, OrderStatus.SORTED,
                 OrderStatus.DELIVERING, OrderStatus.ARRIVED,
                 OrderStatus.COMPLETED, OrderStatus.PARTIAL_COMPLETED,
                 OrderStatus.REFUNDING -> {
                sourceType = "DUPLICATE_PAY";
                reason = "订单已支付，本次为重复扣款";
            }
            default -> {
                sourceType = "LATE_PAY";
                reason = "订单状态异常(" + order.getStatus() + ")下收到支付";
            }
        }

        RefundRecordPO refund = new RefundRecordPO();
        refund.setRefundNo(BizNoGenerator.next("RF"));
        refund.setOrderId(order.getId());
        refund.setSourceType(sourceType);
        refund.setSourceNo(pay.getPayNo());
        refund.setAmountCent(pay.getAmountCent());
        refund.setStatus("INIT");
        refund.setRemark(reason + " orderNo=" + order.getOrderNo());
        try {
            refundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            // uk_source 唯一键：这笔支付已经生成过退款单了，直接结束
            log.info("该支付已存在退款单，忽略重复生成 payNo={}", pay.getPayNo());
            return;
        }

        log.warn("{}：订单 {} 状态={}，已生成退款单 {}",
                reason, order.getOrderNo(), order.getStatus(), refund.getRefundNo());
    }
}
