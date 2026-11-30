package com.freshmart.fulfillment;

import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.StockOpsMapper;
import com.freshmart.stock.StockRedisService;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 缺货补发：用户选择"明天再送"，把这一行挪到下一履约日。
 *
 * <p><b>怎么实现的</b>：不新写一套履约逻辑，而是**把这一行挪到下一日的一张 0 元订单上**。
 * 这样明天的截单 / 集单采购 / 到货分配 / 分拣称重 / 配送 / 自提，全部复用现有链路——
 * 补发单在明天就是一张普通的已支付订单，只是金额为 0（钱早在原单收过了）。
 *
 * <p><b>为什么金额是 0 而不是照抄原价</b>：
 * 钱已经收在原单上了，补发单再记一次金额就等于重复计收入。
 * 对账只统计"产生过资金流的订单"（{@code paid > 0} 或已取消），0 元单天然不进对账，
 * 而原单因为没退款、应收保持原值，两边差额都是 0。
 *
 * <p><b>为什么最多补发一次</b>：如果明天又缺货，再往后挪就变成"这行货在系统里活一周"，
 * 对账、客服、仓库都受不了。所以补发过的行再缺就只能退款。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReshipService {

    public static final String RESHIPPED = "RESHIPPED";
    private static final int MAX_RESHIP = 1;

    private final SaleOrderItemMapper itemMapper;
    private final SaleOrderMapper orderMapper;
    private final StockOpsMapper stockOpsMapper;
    private final StockRedisService stockRedis;
    private final PickupBatchMapper batchMapper;
    private final RefundRecordMapper refundMapper;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> reship(Long itemId) {
        SaleOrderItemPO item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }
        if (!SubstituteService.PENDING.equals(item.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该行当前状态 " + item.getStatus() + "，不是待处理");
        }
        if (item.getReshipCount() != null && item.getReshipCount() >= MAX_RESHIP) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "这一行已经补发过一次了，再缺只能退款（不能一直往后挪）");
        }
        SaleOrderPO origin = orderMapper.selectById(item.getOrderId());
        if (origin == null) {
            throw new BizException(ResultCode.NOT_FOUND, "原订单不存在");
        }
        LocalDate nextDate = origin.getSalesDate().plusDays(1);

        // 先占明天的库存：占不到就别改任何数据
        int rows = stockOpsMapper.incrReserved(nextDate, item.getSkuId(), item.getQuantity());
        if (rows == 0) {
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH,
                    "明天该商品可售量不够（库存行不存在或计划量已被占满），补发不了；可以改成退款或换货");
        }
        stockRedis.evict(nextDate, item.getSkuId());
        // 今天这条不交付了，释放今天的预占
        stockOpsMapper.decrReserved(origin.getSalesDate(), item.getSkuId(), item.getQuantity());
        stockRedis.evict(origin.getSalesDate(), item.getSkuId());

        // 建 0 元补发单
        SaleOrderPO reship = new SaleOrderPO();
        reship.setOrderNo(BizNoGenerator.next("FM"));
        reship.setUserId(origin.getUserId());
        reship.setPointId(origin.getPointId());
        reship.setSalesDate(nextDate);
        reship.setStatus(OrderStatus.PAID);
        reship.setItemAmountCent(item.getItemAmountCent());
        reship.setPayAmountCent(0L);
        reship.setRefundAmountCent(0L);
        // 继承原单支付时间：明天分配时"先付先得"的优先级不打折
        reship.setPayTime(origin.getPayTime());
        // expire_time 是 NOT NULL（原表没有默认值）；补发单已经是 PAID，
        // 超时关单任务只扫 PENDING_PAY，所以给个当前时间就行
        reship.setExpireTime(java.time.LocalDateTime.now());
        reship.setRemark("补发单，原单 " + origin.getOrderNo());
        reship.setOriginOrderNo(origin.getOrderNo());
        reship.setVersion(0);
        orderMapper.insert(reship);

        SaleOrderItemPO line = new SaleOrderItemPO();
        line.setOrderId(reship.getId());
        line.setSkuId(item.getSkuId());
        line.setSkuName(item.getSkuName());
        line.setUnitPriceCent(item.getUnitPriceCent());
        line.setQuantity(item.getQuantity());
        line.setEstWeightG(item.getEstWeightG());
        line.setItemAmountCent(item.getItemAmountCent());
        line.setRefundCent(0L);
        line.setStatus("NORMAL");
        line.setReshipCount(1);
        itemMapper.insert(line);

        SaleOrderItemPO upd = new SaleOrderItemPO();
        upd.setId(item.getId());
        upd.setStatus(RESHIPPED);
        upd.setReshipCount((item.getReshipCount() == null ? 0 : item.getReshipCount()) + 1);
        itemMapper.updateById(upd);

        // 今天的缺货行原本把分拣任务作废了，这里不需要恢复：今天确实不送这件货
        log.info("缺货补发 orderNo={} 行 {} -> 补发单 {}（{}）",
                origin.getOrderNo(), itemId, reship.getOrderNo(), nextDate);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("itemId", itemId);
        r.put("status", RESHIPPED);
        r.put("reshipOrderNo", reship.getOrderNo());
        r.put("reshipSalesDate", nextDate.toString());
        r.put("message", "已安排 " + nextDate + " 补发，补发单 " + reship.getOrderNo() + "，不需要再付钱");
        return r;
    }

    /**
     * 取消补发：用户等不了了，要把钱退回来。
     *
     * <p><b>为什么退在原单上</b>：补发单是 0 元的履约凭证，钱一直在原单上。
     * 所以流程是「作废补发单 → 释放明天库存 → 在原单那一行上生成缺货退款」，
     * 绝对不能去退补发单（0 元没得退），也不能把退款挂在补发单上（资金流会错位）。
     *
     * <p><b>什么时候不能取消</b>：补发单所在批次已经 `SORTED`（货已经拣完准备送）。
     * 那时候货在路上，只能等收到后走售后。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> cancelReship(Long itemId) {
        SaleOrderItemPO item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }
        if (!RESHIPPED.equals(item.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该行当前状态 " + item.getStatus() + "，不是补发中");
        }
        SaleOrderPO origin = orderMapper.selectById(item.getOrderId());
        if (origin == null) {
            throw new BizException(ResultCode.NOT_FOUND, "原订单不存在");
        }

        SaleOrderPO reship = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOriginOrderNo, origin.getOrderNo())
                .eq(SaleOrderPO::getStatus, OrderStatus.PAID)
                .orderByDesc(SaleOrderPO::getId)
                .last("limit 1"));

        if (reship != null) {
            PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                    .eq(PickupBatchPO::getSalesDate, reship.getSalesDate())
                    .eq(PickupBatchPO::getPointId, reship.getPointId())
                    .orderByAsc(PickupBatchPO::getId)
                    .last("limit 1"));
            if (batch != null && List.of("SORTED", "DELIVERING", "FINISHED", "ABNORMAL")
                    .contains(batch.getStatus())) {
                throw new BizException(ResultCode.BIZ_ERROR,
                        "补发单已经「" + batch.getStatus() + "」，货在路上了，取消不了；到货后可以走售后");
            }
            // 作废补发单与它的行（0 元，本身没有钱可退）
            SaleOrderPO updOrder = new SaleOrderPO();
            updOrder.setId(reship.getId());
            updOrder.setStatus(OrderStatus.CANCELLED);
            orderMapper.updateById(updOrder);
            itemMapper.update(null, Wrappers.<SaleOrderItemPO>lambdaUpdate()
                    .set(SaleOrderItemPO::getStatus, "SHORTAGE")
                    .eq(SaleOrderItemPO::getOrderId, reship.getId()));
            // 明天的预占释放掉
            stockOpsMapper.decrReserved(reship.getSalesDate(), item.getSkuId(), item.getQuantity());
            stockRedis.evict(reship.getSalesDate(), item.getSkuId());
            log.info("取消补发：补发单 {} 作废，释放 {} 的预占", reship.getOrderNo(), reship.getSalesDate());
        }

        // 原行回到缺货，钱退在这里
        long refundCent = item.getItemAmountCent() == null ? 0L : item.getItemAmountCent();
        SaleOrderItemPO updItem = new SaleOrderItemPO();
        updItem.setId(item.getId());
        updItem.setStatus("SHORTAGE");
        updItem.setRefundCent(refundCent);
        itemMapper.updateById(updItem);

        RefundRecordPO refund = new RefundRecordPO();
        refund.setRefundNo(BizNoGenerator.next("RF"));
        refund.setOrderId(origin.getId());
        refund.setSourceType("SHORTAGE");
        refund.setSourceNo(origin.getOrderNo() + ":" + item.getId());
        refund.setAmountCent(refundCent);
        refund.setStatus("INIT");
        refund.setRemark("取消补发，按原价退款 sku=" + item.getSkuName());
        try {
            refundMapper.insert(refund);
        } catch (org.springframework.dao.DuplicateKeyException e) {
            log.info("取消补发的退款单已存在 orderNo={} itemId={}", origin.getOrderNo(), item.getId());
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("itemId", itemId);
        r.put("status", "SHORTAGE");
        r.put("refundCent", refundCent);
        r.put("message", "已取消补发，按原价退款 " + refundCent + " 分（60 秒内到账）");
        return r;
    }
}
