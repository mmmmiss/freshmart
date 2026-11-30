package com.freshmart.settlement;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.calc.SettlementCalculator;
import com.freshmart.domain.po.PaymentPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SettlementItemPO;
import com.freshmart.domain.po.SettlementPO;
import com.freshmart.mapper.PaymentMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SettlementItemMapper;
import com.freshmart.mapper.SettlementMapper;
import com.freshmart.settlement.vo.SettlementVO;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 对账：按「履约日 × 自提点」把账对平。
 *
 * <pre>
 * 应收（净应收） = 订单应付 - 商品类退款（缺货/称重/售后）
 * 实收           = 支付成功合计
 * 应退           = 所有退款单（不含失败）
 * 差额           = (实收 - 应退) - 应收
 * </pre>
 *
 * 为什么这么算：退款分两类——
 * <ul>
 *   <li>商品类（缺货/称重/售后）：货少给了，用户本就不该付这部分，所以冲减"应收"</li>
 *   <li>资金类（重复支付/迟到支付）：货没问题，多收的钱要退回去，不冲减"应收"</li>
 * </ul>
 * 只有把两类分开，"差额 = 0"才等价于"账是平的"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SettlementService {

    private final PickupBatchMapper batchMapper;
    private final PickupPointMapper pointMapper;
    private final SaleOrderMapper orderMapper;
    private final PaymentMapper paymentMapper;
    private final RefundRecordMapper refundMapper;
    private final SettlementMapper settlementMapper;
    private final SettlementItemMapper itemMapper;

    @Transactional(rollbackFor = Exception.class)
    public int generate(LocalDate salesDate) {
        List<PickupBatchPO> batches = batchMapper.selectList(Wrappers.<PickupBatchPO>lambdaQuery()
                .eq(PickupBatchPO::getSalesDate, salesDate));
        if (batches.isEmpty()) {
            throw new BizException(ResultCode.BIZ_ERROR, "该履约日还没有批次，无法对账");
        }

        int count = 0;
        for (PickupBatchPO batch : batches) {
            List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                    .eq(SaleOrderPO::getSalesDate, salesDate)
                    .eq(SaleOrderPO::getPointId, batch.getPointId()));
            if (orders.isEmpty()) {
                continue;
            }
            List<Long> orderIds = orders.stream().map(SaleOrderPO::getId).toList();

            Map<Long, Long> paidByOrder = new HashMap<>();
            paymentMapper.selectList(Wrappers.<PaymentPO>lambdaQuery()
                            .in(PaymentPO::getOrderId, orderIds)
                            .eq(PaymentPO::getStatus, "SUCCESS"))
                    .forEach(p -> paidByOrder.merge(p.getOrderId(), p.getAmountCent(), Long::sum));

            // 对账口径：只统计「产生过资金流」的订单。待支付/超时关单的订单钱还没进来，
            // 若把它们算进应收，差额就会是一个假差异（运营会去追一笔根本不存在的账）。
            List<SaleOrderPO> settled = orders.stream()
                    .filter(o -> SettlementCalculator.inScope(
                            OrderStatus.CANCELLED.equals(o.getStatus()),
                            paidByOrder.getOrDefault(o.getId(), 0L)))
                    .toList();
            if (settled.isEmpty()) {
                continue;
            }
            List<Long> settledOrderIds = settled.stream().map(SaleOrderPO::getId).toList();

            Map<Long, Long> goodsRefundByOrder = new HashMap<>();
            Map<Long, Long> allRefundByOrder = new HashMap<>();
            Map<Long, String> refundTypeByOrder = new HashMap<>();
            refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                            .in(RefundRecordPO::getOrderId, settledOrderIds)
                            .in(RefundRecordPO::getStatus, List.of("INIT", "PROCESSING", "SUCCESS")))
                    .forEach(r -> {
                        long amt = r.getAmountCent() == null ? 0 : r.getAmountCent();
                        allRefundByOrder.merge(r.getOrderId(), amt, Long::sum);
                        if (SettlementCalculator.isGoodsRefund(r.getSourceType())) {
                            goodsRefundByOrder.merge(r.getOrderId(), amt, Long::sum);
                        }
                        refundTypeByOrder.putIfAbsent(r.getOrderId(), r.getSourceType());
                    });

            long orderAmount = 0;
            long paidAmount = 0;
            long refundAmount = 0;
            for (SaleOrderPO o : settled) {
                long paid = paidByOrder.getOrDefault(o.getId(), 0L);
                long allRefund = allRefundByOrder.getOrDefault(o.getId(), 0L);
                long goodsRefund = goodsRefundByOrder.getOrDefault(o.getId(), 0L);
                orderAmount += receivable(o, goodsRefund);
                paidAmount += paid;
                refundAmount += allRefund;
            }
            long diff = SettlementCalculator.diff(paidAmount, refundAmount, orderAmount);

            SettlementPO settlement = settlementMapper.selectOne(Wrappers.<SettlementPO>lambdaQuery()
                    .eq(SettlementPO::getSalesDate, salesDate)
                    .eq(SettlementPO::getPointId, batch.getPointId()));
            boolean isNew = settlement == null;
            if (isNew) {
                settlement = new SettlementPO();
                settlement.setSettlementNo("ST" + salesDate.toString().replace("-", "") + "-" + batch.getPointId());
                settlement.setSalesDate(salesDate);
                settlement.setPointId(batch.getPointId());
            }
            settlement.setOrderAmountCent(orderAmount);
            settlement.setPaidAmountCent(paidAmount);
            settlement.setRefundAmountCent(refundAmount);
            settlement.setDiffCent(diff);
            settlement.setStatus(SettlementCalculator.status(diff));
            if (isNew) {
                settlementMapper.insert(settlement);
            } else {
                settlementMapper.updateById(settlement);
                itemMapper.delete(Wrappers.<SettlementItemPO>lambdaQuery()
                        .eq(SettlementItemPO::getSettlementId, settlement.getId()));
            }

            for (SaleOrderPO o : settled) {
                long paid = paidByOrder.getOrDefault(o.getId(), 0L);
                long allRefund = allRefundByOrder.getOrDefault(o.getId(), 0L);
                long goodsRefund = goodsRefundByOrder.getOrDefault(o.getId(), 0L);
                long receivable = receivable(o, goodsRefund);

                SettlementItemPO item = new SettlementItemPO();
                item.setSettlementId(settlement.getId());
                item.setOrderId(o.getId());
                item.setOrderAmountCent(receivable);
                item.setPaidAmountCent(paid);
                item.setRefundAmountCent(allRefund);
                item.setDiffCent(SettlementCalculator.diff(paid, allRefund, receivable));
                item.setDiffType(refundTypeByOrder.getOrDefault(o.getId(), "NONE"));
                itemMapper.insert(item);
            }
            count++;
        }

        log.info("对账生成完成 salesDate={} 自提点 {} 个", salesDate, count);
        return count;
    }

    /** 净应收：取消订单为 0；否则应付减商品类退款（不低于 0），规则见 SettlementCalculator */
    private long receivable(SaleOrderPO o, long goodsRefund) {
        long pay = o.getPayAmountCent() == null ? 0 : o.getPayAmountCent();
        return SettlementCalculator.receivable(OrderStatus.CANCELLED.equals(o.getStatus()), pay, goodsRefund);
    }

    public List<SettlementVO> list(LocalDate salesDate) {
        return settlementMapper.selectList(Wrappers.<SettlementPO>lambdaQuery()
                        .eq(salesDate != null, SettlementPO::getSalesDate, salesDate)
                        .orderByDesc(SettlementPO::getId))
                .stream().map(s -> toVO(s, false)).toList();
    }

    public SettlementVO detail(Long id) {
        SettlementPO s = settlementMapper.selectById(id);
        if (s == null) {
            throw new BizException(ResultCode.NOT_FOUND, "对账单不存在");
        }
        return toVO(s, true);
    }

    private SettlementVO toVO(SettlementPO s, boolean withItems) {
        SettlementVO vo = new SettlementVO();
        vo.setId(s.getId());
        vo.setSettlementNo(s.getSettlementNo());
        vo.setSalesDate(s.getSalesDate());
        vo.setPointId(s.getPointId());
        vo.setStatus(s.getStatus());
        vo.setOrderAmountCent(s.getOrderAmountCent());
        vo.setPaidAmountCent(s.getPaidAmountCent());
        vo.setRefundAmountCent(s.getRefundAmountCent());
        vo.setDiffCent(s.getDiffCent());
        PickupPointPO point = pointMapper.selectById(s.getPointId());
        vo.setPointName(point == null ? "" : point.getName());

        if (withItems) {
            Map<Long, String> orderNo = new HashMap<>();
            List<SettlementItemPO> items = itemMapper.selectList(Wrappers.<SettlementItemPO>lambdaQuery()
                    .eq(SettlementItemPO::getSettlementId, s.getId()));
            items.forEach(i -> orderNo.computeIfAbsent(i.getOrderId(), id -> {
                SaleOrderPO o = orderMapper.selectById(id);
                return o == null ? "" : o.getOrderNo();
            }));
            vo.setItems(items.stream().map(i -> {
                SettlementVO.ItemVO iv = new SettlementVO.ItemVO();
                iv.setOrderNo(orderNo.get(i.getOrderId()));
                iv.setOrderAmountCent(i.getOrderAmountCent());
                iv.setPaidAmountCent(i.getPaidAmountCent());
                iv.setRefundAmountCent(i.getRefundAmountCent());
                iv.setDiffCent(i.getDiffCent());
                iv.setDiffType(i.getDiffType());
                return iv;
            }).toList());
        }
        return vo;
    }
}
