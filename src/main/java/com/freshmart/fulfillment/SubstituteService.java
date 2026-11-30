package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SortingTaskPO;
import com.freshmart.fulfillment.vo.SubstituteCandidateVO;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SortingTaskMapper;
import com.freshmart.mapper.StockOpsMapper;
import com.freshmart.mapper.SubstituteMapper;
import com.freshmart.stock.StockRedisService;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 缺货替换（docs/01 §8.5）。
 *
 * <p>规则：
 * <ul>
 *   <li>缺货且有同品类、价格不高于原价、当日可售足够的替代 SKU → 该行转入
 *       {@code TO_SUBSTITUTE}，<b>先不退款</b>，等用户三选一或运营确认</li>
 *   <li>确认替换：扣替代 SKU 的可售、把行换成新商品、差价（原价−新价）即时退款</li>
 *   <li>放弃替换 / 没有候选：回落到原来的「缺货 + 全额退款」</li>
 * </ul>
 *
 * <p>为什么必须有人确认而不是自动换：替换是把用户没同意过的东西给他，
 * 只在"用户自己选了换货 + 确实有当日余量"两个条件同时成立时才做；否则退款最安全。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubstituteService {

    public static final String PENDING = "TO_SUBSTITUTE";
    public static final String SUBSTITUTED = "SUBSTITUTED";

    private final SaleOrderItemMapper itemMapper;
    private final SaleOrderMapper orderMapper;
    private final ProductSkuMapper skuMapper;
    private final SubstituteMapper substituteMapper;
    private final StockOpsMapper stockOpsMapper;
    private final StockRedisService stockRedis;
    private final RefundRecordMapper refundMapper;
    private final SortingTaskMapper taskMapper;
    private final PickupBatchMapper batchMapper;

    /** 待处理列表：每个缺货行 + 可选的替代候选 */
    public List<Map<String, Object>> pending(Long pointId) {
        List<SaleOrderItemPO> items = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getStatus, PENDING)
                .orderByAsc(SaleOrderItemPO::getId));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (SaleOrderItemPO item : items) {
            SaleOrderPO order = orderMapper.selectById(item.getOrderId());
            if (order == null) {
                continue;
            }
            if (pointId != null && !pointId.equals(order.getPointId())) {
                continue;
            }
            ProductSkuPO sku = skuMapper.selectById(item.getSkuId());
            List<SubstituteCandidateVO> candidates = sku == null ? List.of()
                    : substituteMapper.findCandidates(sku.getSpuId(), sku.getId(),
                    item.getUnitPriceCent(), item.getQuantity(), order.getSalesDate());

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("itemId", item.getId());
            row.put("orderNo", order.getOrderNo());
            row.put("salesDate", order.getSalesDate());
            row.put("pointId", order.getPointId());
            row.put("skuId", item.getSkuId());
            row.put("skuName", item.getSkuName());
            row.put("quantity", item.getQuantity());
            row.put("unitPriceCent", item.getUnitPriceCent());
            row.put("amountCent", item.getItemAmountCent());
            row.put("candidates", candidates);
            rows.add(row);
        }
        return rows;
    }

    /**
     * 确认替换。
     *
     * <p>支持「部分替换」：缺 3 件、替代品只有 2 件时，换 2 件、剩下 1 件按原价退款。
     * 做法是把原行改成「已替换的 2 件」，再拆一行「缺货 1 件」出来——因为一行只能有一个状态。
     *
     * @param qty 要替换的件数；null 或 ≤0 表示整行
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> confirm(Long itemId, Long substituteSkuId, Integer qty) {
        SaleOrderItemPO item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }
        if (!PENDING.equals(item.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该行当前状态 " + item.getStatus() + "，不是待替换");
        }
        SaleOrderPO order = orderMapper.selectById(item.getOrderId());
        ProductSkuPO sub = skuMapper.selectById(substituteSkuId);
        if (sub == null || sub.getStatus() == null || sub.getStatus() != 1) {
            throw new BizException(ResultCode.NOT_FOUND, "替代商品不存在或已下架");
        }
        if (sub.getPriceCent() > item.getUnitPriceCent()) {
            throw new BizException(ResultCode.PARAM_INVALID, "替代商品价格不能高于原商品（等价替换）");
        }

        // 替换是有截止时间的：批次一旦分拣完成（开始称重打包、准备发车）就不能再换了
        assertSubstituteWindowOpen(order);

        int totalQty = item.getQuantity();
        int subQty = (qty == null || qty <= 0) ? totalQty : Math.min(qty, totalQty);
        int remainQty = totalQty - subQty;

        // 到货之后，"还能拿多少现货"不是 plan − reserved，而是「实收 − 已卖」。
        // 用计划量算会两头都错：到货不足时高估（换给用户才发现没货）、到货超量时低估（有货却换不了）。
        Integer onHand = stockOpsMapper.selectOnHand(order.getSalesDate(), substituteSkuId);
        int replaceable = onHand == null ? 0 : Math.max(onHand, 0);
        if (replaceable < subQty) {
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH,
                    "替代商品现在只拿得出 " + replaceable + " 件（按「已到货 − 已卖出」算），不够换 "
                            + subQty + " 件；可以少换几件，或者直接放弃并退款");
        }
        // 扣替代 SKU 的可售：DB 是账本，Redis 直接失效让它按 DB 重新预热
        int rows = stockOpsMapper.incrReserved(order.getSalesDate(), substituteSkuId, subQty);
        if (rows == 0) {
            throw new BizException(ResultCode.STOCK_NOT_ENOUGH,
                    "替代商品当日计划量不够了（可售 " + replaceable + " 件但计划量只剩更少），"
                            + "可以去 ② 页把计划量调大再试");
        }
        // 原 SKU 的预占整行释放（这件货本来就没到）
        stockOpsMapper.decrReserved(order.getSalesDate(), item.getSkuId(), totalQty);
        stockRedis.evict(order.getSalesDate(), substituteSkuId);
        stockRedis.evict(order.getSalesDate(), item.getSkuId());

        long diffCent = (item.getUnitPriceCent() - sub.getPriceCent()) * subQty;
        // 幂等：这一行如果已经记过替换差价，就不再重复累加（状态被改回来重跑时会发生）
        Long diffExists = refundMapper.selectCount(Wrappers.<RefundRecordPO>lambdaQuery()
                .eq(RefundRecordPO::getSourceType, "SUBSTITUTE")
                .eq(RefundRecordPO::getSourceNo, order.getOrderNo() + ":" + item.getId()));
        boolean diffRefunded = diffExists != null && diffExists > 0;

        SaleOrderItemPO update = new SaleOrderItemPO();
        update.setId(item.getId());
        update.setSubstituteSkuId(substituteSkuId);
        update.setStatus(SUBSTITUTED);
        // 行单价/行金额跟着换成新商品：否则订单明细里"商品换了但金额没变"，运营会以为有 bug。
        // 订单实付不变（用户已经付过钱），差额走退款单，所以对账口径不受影响。
        update.setQuantity(subQty);
        update.setUnitPriceCent(sub.getPriceCent());
        update.setItemAmountCent(sub.getPriceCent() * subQty);
        // est_weight_g 存的是整行标称重量合计（W0），下单时是"每份重量 × 数量"；
        // 这里漏乘数量的话，3 份 1000g 的砂糖橘会显示成 1000g，称重差异直接算成 +200%。
        update.setEstWeightG(sub.getEstWeightG() * subQty);
        if (!diffRefunded) {
            update.setRefundCent((item.getRefundCent() == null ? 0L : item.getRefundCent()) + diffCent);
        }
        itemMapper.updateById(update);

        // 缺货那一步把这一行的分拣任务作废了（SKIPPED），不重新捡起来的话，
        // 替代品到了没有任何人会去称重，这一行就永远等不到分拣完成。
        int revived = taskMapper.update(null, Wrappers.<SortingTaskPO>lambdaUpdate()
                .set(SortingTaskPO::getSkuId, substituteSkuId)
                .set(SortingTaskPO::getPlanQty, subQty)
                .set(SortingTaskPO::getStatus, "PENDING")
                .eq(SortingTaskPO::getOrderItemId, item.getId())
                .eq(SortingTaskPO::getStatus, "SKIPPED"));
        if (revived > 0) {
            log.info("替换后重建分拣任务 itemId={} 新SKU={} 件数={}", item.getId(), substituteSkuId, subQty);
        } else {
            // 这一行从来就没有分拣任务（比如先到货、后来才点"生成分拣任务"，那时它已经是待替换被跳过了）。
            // 不补一条的话，替代品到了依旧没人称重。
            Long exists = taskMapper.selectCount(Wrappers.<SortingTaskPO>lambdaQuery()
                    .eq(SortingTaskPO::getOrderItemId, item.getId()));
            if (exists == null || exists == 0) {
                createTask(item, order, substituteSkuId, subQty);
            }
        }

        String refundNo = null;
        if (diffCent > 0 && !diffRefunded) {
            RefundRecordPO refund = new RefundRecordPO();
            refund.setRefundNo(BizNoGenerator.next("RF"));
            refund.setOrderId(order.getId());
            refund.setSourceType("SUBSTITUTE");
            refund.setSourceNo(order.getOrderNo() + ":" + item.getId());
            refund.setAmountCent(diffCent);
            refund.setStatus("INIT");
            refund.setRemark("替换差价退款：" + item.getSkuName() + " → " + sub.getName());
            try {
                refundMapper.insert(refund);
                refundNo = refund.getRefundNo();
            } catch (DuplicateKeyException e) {
                log.info("替换差价退款已存在 orderNo={} itemId={}", order.getOrderNo(), item.getId());
            }
        }
        // 换不了的剩下几件：拆一行出来按原价退款（一行只能有一个状态）
        Long remainderItemId = null;
        long remainderRefundCent = 0L;
        if (remainQty > 0) {
            int unitWeight = totalQty > 0 ? item.getEstWeightG() / totalQty : 0;
            SaleOrderItemPO rest = new SaleOrderItemPO();
            rest.setOrderId(order.getId());
            rest.setSkuId(item.getSkuId());
            rest.setSkuName(item.getSkuName());
            rest.setUnitPriceCent(item.getUnitPriceCent());
            rest.setQuantity(remainQty);
            rest.setEstWeightG(unitWeight * remainQty);
            rest.setItemAmountCent(item.getUnitPriceCent() * remainQty);
            rest.setRefundCent(item.getUnitPriceCent() * remainQty);
            rest.setStatus("SHORTAGE");
            itemMapper.insert(rest);
            remainderItemId = rest.getId();
            remainderRefundCent = rest.getRefundCent();
            createShortageRefund(order, rest,
                    "部分替换后剩余缺货退款：" + item.getSkuName() + " ×" + remainQty);
        }

        log.info("替换确认 orderNo={} {} -> {} 换 {} 件、剩 {} 件退款 {} 分、差价 {} 分",
                order.getOrderNo(), item.getSkuName(), sub.getName(), subQty, remainQty,
                remainderRefundCent, diffCent);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("itemId", item.getId());
        result.put("substituteSkuId", substituteSkuId);
        result.put("substituteName", sub.getName());
        result.put("substituteQty", subQty);
        result.put("remainderQty", remainQty);
        result.put("remainderItemId", remainderItemId);
        result.put("remainderRefundCent", remainderRefundCent);
        result.put("diffRefundCent", diffCent);
        result.put("refundNo", refundNo == null ? "" : refundNo);
        return result;
    }

    /** 拆出来的缺货行要单独一张退款单，幂等键是 订单号:新行ID */
    private void createShortageRefund(SaleOrderPO order, SaleOrderItemPO item, String remark) {
        RefundRecordPO refund = new RefundRecordPO();
        refund.setRefundNo(BizNoGenerator.next("RF"));
        refund.setOrderId(order.getId());
        refund.setSourceType("SHORTAGE");
        refund.setSourceNo(order.getOrderNo() + ":" + item.getId());
        refund.setAmountCent(item.getRefundCent());
        refund.setStatus("INIT");
        refund.setRemark(remark);
        try {
            refundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            log.info("剩余缺货退款已存在 orderNo={} itemId={}", order.getOrderNo(), item.getId());
        }
    }

    /**
     * 替换的截止时间 = 分拣称重完成之前。
     *
     * <p>批次一旦 `SORTED` / `DELIVERING` / `FINISHED`，货已经称完、打包甚至上车了。
     * 这时候再确认替换，会把已作废的分拣任务复活成待称重，但批次状态不会回退——
     * 结果是一件没称重的货跟着车送出去，退款和实物都对不上。
     */
    private void assertSubstituteWindowOpen(SaleOrderPO order) {
        PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                .eq(PickupBatchPO::getSalesDate, order.getSalesDate())
                .eq(PickupBatchPO::getPointId, order.getPointId())
                .orderByAsc(PickupBatchPO::getId)
                .last("limit 1"));
        if (batch == null) {
            return;
        }
        String s = batch.getStatus();
        if ("SORTED".equals(s) || "DELIVERING".equals(s)
                || "FINISHED".equals(s) || "ABNORMAL".equals(s)) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "该批次已「" + s + "」，替换截止时间已过（必须在分拣称重完成前确认），只能按缺货退款");
        }
    }

    /** 给替代行补一条分拣任务（调用方已确认该行没有任务） */
    private void createTask(SaleOrderItemPO item, SaleOrderPO order, Long skuId, int qty) {
        PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                .eq(PickupBatchPO::getSalesDate, order.getSalesDate())
                .eq(PickupBatchPO::getPointId, order.getPointId())
                .orderByAsc(PickupBatchPO::getId)
                .last("limit 1"));
        if (batch == null) {
            log.warn("替换补分拣任务失败：找不到批次 orderNo={}", order.getOrderNo());
            return;
        }
        SortingTaskPO task = new SortingTaskPO();
        task.setTaskNo("T" + batch.getBatchNo() + "-" + item.getId());
        task.setBatchId(batch.getId());
        task.setOrderId(order.getId());
        task.setOrderItemId(item.getId());
        task.setSkuId(skuId);
        task.setPlanQty(qty);
        task.setStatus("PENDING");
        task.setAssigneeId(0L);
        task.setShortageQty(0);
        taskMapper.insert(task);
        log.info("替换后新建分拣任务 itemId={} 新SKU={}", item.getId(), skuId);
    }

    /** 放弃替换：回落到「缺货 + 全额退款」 */    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> giveUp(Long itemId) {
        SaleOrderItemPO item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }
        if (!PENDING.equals(item.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该行当前状态 " + item.getStatus() + "，不是待替换");
        }
        SaleOrderPO order = orderMapper.selectById(item.getOrderId());
        long refundCent = item.getUnitPriceCent() * item.getQuantity();

        // 幂等：这一行如果已经退过款，就别再加一次（曾经因为状态被改回去导致 refund_cent 翻倍）
        Long already = refundMapper.selectCount(Wrappers.<RefundRecordPO>lambdaQuery()
                .eq(RefundRecordPO::getSourceType, "SHORTAGE")
                .eq(RefundRecordPO::getSourceNo, order.getOrderNo() + ":" + item.getId()));
        boolean refunded = already != null && already > 0;

        SaleOrderItemPO update = new SaleOrderItemPO();
        update.setId(item.getId());
        update.setStatus("SHORTAGE");
        // 放弃替换 = 整行全额退款，所以是"设为"而不是"累加"
        update.setRefundCent(refunded ? (item.getRefundCent() == null ? refundCent : item.getRefundCent()) : refundCent);
        itemMapper.updateById(update);

        if (!refunded) {
            RefundRecordPO refund = new RefundRecordPO();
            refund.setRefundNo(BizNoGenerator.next("RF"));
            refund.setOrderId(order.getId());
            refund.setSourceType("SHORTAGE");
            refund.setSourceNo(order.getOrderNo() + ":" + item.getId());
            refund.setAmountCent(refundCent);
            refund.setStatus("INIT");
            refund.setRemark("放弃替换，缺货退款 sku=" + item.getSkuName());
            try {
                refundMapper.insert(refund);
            } catch (DuplicateKeyException e) {
                log.info("缺货退款已存在 orderNo={} itemId={}", order.getOrderNo(), item.getId());
            }
        } else {
            log.info("该行已退过款，跳过退款单 orderNo={} itemId={}", order.getOrderNo(), item.getId());
        }
        log.info("放弃替换 orderNo={} item={} 退款 {} 分", order.getOrderNo(), itemId, refundCent);
        return Map.of("itemId", itemId, "status", "SHORTAGE", "refundCent", refundCent);
    }
}
