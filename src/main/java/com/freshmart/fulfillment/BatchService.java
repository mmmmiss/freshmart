package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.BatchItemPO;
import com.freshmart.domain.po.InboundOrderPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.PurchaseOrderItemPO;
import com.freshmart.domain.po.PurchaseOrderPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SupplierPO;
import com.freshmart.fulfillment.vo.CloseResultVO;
import com.freshmart.mapper.BatchItemMapper;
import com.freshmart.mapper.InboundOrderMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.PurchaseOrderItemMapper;
import com.freshmart.mapper.PurchaseOrderMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SupplierMapper;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 截单集单 + 生成采购单。
 *
 * <p><b>可重复执行（增量）</b>：截单不是"一次性开关"，而是一个可以反复跑的批处理。
 * 每次执行都会用最新的已支付订单重算批次明细：
 * <ul>
 *   <li>新出现的自提点 → 新建批次</li>
 *   <li>已有批次 → 重算订单数/件数/明细（把后来下的单并进来）</li>
 *   <li>采购单：只有在"该日还没开始到货"时才重建；已到货则跳过，避免把实收数冲掉</li>
 * </ul>
 * 规则来自 docs/01 §7，时间轴来自 docs/07。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper orderItemMapper;
    private final PickupBatchMapper batchMapper;
    private final BatchItemMapper batchItemMapper;
    private final PurchaseOrderMapper poMapper;
    private final PurchaseOrderItemMapper poItemMapper;
    private final InboundOrderMapper inboundMapper;
    private final ProductSkuMapper skuMapper;
    private final SupplierMapper supplierMapper;
    private final com.freshmart.mapper.StockPlanMapper stockPlanMapper;

    /**
     * 补采：截单之后又来了新订单，按「新增需求」再补一张采购单。
     *
     * <p>为什么需要：截单时的采购单是按当时的订单算的。截单后仍可能有订单进来
     * （比如运营手动改单、用户踩点支付成功），这时候货不够，但原来的采购单已经发给供应商了，
     * 不能重算——只能按差额再下一轮（round_no = 2、3…）。
     *
     * <p>幂等：算的是「需求 − 已采购」，只要没新增需求就返回 0，重复点不会重复下单。
     *
     * @return poCount/poItemCount/message
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replenish(Long batchId) {
        PickupBatchPO batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BizException(ResultCode.NOT_FOUND, "批次不存在");
        }
        return replenishByDate(batch.getSalesDate());
    }

    /**
     * 按履约日补采。
     * <p>截单时如果该日已经到过货，会自动走这里——新增需求必须当场补采，
     * 否则新订单在到货页看不到任何可收的单，运营就卡住了。
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> replenishByDate(LocalDate salesDate) {

        // 需求只算 NORMAL 的行：缺货行已经退款、替换行的货从替代 SKU 出，都不该再买
        Map<Long, Long> demand = stockPlanMapper.sumDemandToDeliver(salesDate).stream()
                .collect(java.util.stream.Collectors.toMap(
                        com.freshmart.domain.vo.SkuQtyVO::getSkuId,
                        v -> v.getQty() == null ? 0L : v.getQty(), Long::sum));
        Map<Long, Long> purchased = stockPlanMapper.sumPurchased(salesDate).stream()
                .collect(java.util.stream.Collectors.toMap(
                        com.freshmart.domain.vo.SkuQtyVO::getSkuId,
                        v -> v.getQty() == null ? 0L : v.getQty(), Long::sum));

        Map<Long, Integer> gap = new LinkedHashMap<>();
        demand.forEach((skuId, qty) -> {
            long have = purchased.getOrDefault(skuId, 0L);
            int need = (int) Math.max(qty - have, 0L);
            if (need > 0) {
                gap.put(skuId, need);
            }
        });
        if (gap.isEmpty()) {
            long demandTotal = demand.values().stream().mapToLong(Long::longValue).sum();
            long purchasedTotal = purchased.values().stream().mapToLong(Long::longValue).sum();
            log.info("补采检查 salesDate={}：需求 {} 件、已采购 {} 件，缺口 0",
                    salesDate, demandTotal, purchasedTotal);
            return Map.of("poCount", 0, "poItemCount", 0,
                    "message", String.format(
                            "不需要补采：还要交付 %d 件，已采购 %d 件。"
                                    + "采购量本来就带损耗率余量（叶菜 8%%、水果 5%%、肉禽 3%%），"
                                    + "少量新增订单会被这个余量吸收；真要补货可以把计划量调大再点补采。",
                            demandTotal, purchasedTotal));
        }

        int[] counts = buildReplenishOrders(salesDate, gap);
        log.info("补采完成 salesDate={} 采购单 {} 张，明细 {} 行", salesDate, counts[0], counts[1]);
        return Map.of("poCount", counts[0], "poItemCount", counts[1],
                "message", "已按新增需求生成 " + counts[0] + " 张补采单");
    }

    /** 按供应商建补采单：round_no = 该供应商在该日已有最大轮次 + 1 */
    private int[] buildReplenishOrders(LocalDate salesDate, Map<Long, Integer> gapBySku) {
        Map<Long, List<Long>> skusBySupplier = new LinkedHashMap<>();
        Map<Long, ProductSkuPO> skuMap = new HashMap<>();
        for (Long skuId : gapBySku.keySet()) {
            ProductSkuPO sku = skuMapper.selectById(skuId);
            skuMap.put(skuId, sku);
            skusBySupplier.computeIfAbsent(sku.getSupplierId(), k -> new ArrayList<>()).add(skuId);
        }

        int poCount = 0;
        int poItemCount = 0;
        for (Map.Entry<Long, List<Long>> e : skusBySupplier.entrySet()) {
            Long supplierId = e.getKey();
            SupplierPO supplier = supplierMapper.selectById(supplierId);
            int lossRate = supplier == null || supplier.getLossRate() == null ? 0 : supplier.getLossRate();
            int nextRound = poMapper.selectList(Wrappers.<PurchaseOrderPO>lambdaQuery()
                            .eq(PurchaseOrderPO::getSalesDate, salesDate)
                            .eq(PurchaseOrderPO::getSupplierId, supplierId))
                    .stream().mapToInt(p -> p.getRoundNo() == null ? 1 : p.getRoundNo())
                    .max().orElse(0) + 1;

            PurchaseOrderPO po = new PurchaseOrderPO();
            po.setPoNo("PO" + salesDate.format(DAY) + "-" + supplierId + "-R" + nextRound);
            po.setSalesDate(salesDate);
            po.setSupplierId(supplierId);
            po.setRoundNo(nextRound);
            po.setStatus("CREATED");

            long total = 0;
            List<PurchaseOrderItemPO> lines = new ArrayList<>();
            for (Long skuId : e.getValue()) {
                int need = gapBySku.get(skuId);
                int planQty = (int) Math.ceil(need * (100 + lossRate) / 100.0);
                long unitCost = skuMap.get(skuId).getPriceCent();
                long amount = unitCost * planQty;
                total += amount;

                PurchaseOrderItemPO pi = new PurchaseOrderItemPO();
                pi.setSkuId(skuId);
                pi.setPlanQty(planQty);
                pi.setActualQty(0);
                pi.setUnitCostCent(unitCost);
                pi.setAmountCent(amount);
                lines.add(pi);
            }
            po.setTotalAmountCent(total);
            poMapper.insert(po);
            for (PurchaseOrderItemPO pi : lines) {
                pi.setPoId(po.getId());
                poItemMapper.insert(pi);
                poItemCount++;
            }
            poCount++;
        }
        return new int[]{poCount, poItemCount};
    }

    @Transactional(rollbackFor = Exception.class)
    public CloseResultVO close(LocalDate salesDate) {
        // 已支付及之后的订单都要算进来（PAID/SORTING/SORTED/DELIVERING/ARRIVED/COMPLETED），
        // 只排除"未支付"和"已取消"——否则重复截单时会把已经进入分拣的订单从批次里漏掉
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, salesDate)
                .notIn(SaleOrderPO::getStatus, List.of(OrderStatus.PENDING_PAY, OrderStatus.CANCELLED)));
        if (orders.isEmpty()) {
            throw new BizException(ResultCode.BIZ_ERROR, "该履约日没有已支付订单，无法截单");
        }

        List<Long> orderIds = orders.stream().map(SaleOrderPO::getId).toList();
        List<SaleOrderItemPO> allItems = orderItemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .in(SaleOrderItemPO::getOrderId, orderIds));
        Map<Long, List<SaleOrderItemPO>> itemsByOrder = allItems.stream()
                .collect(Collectors.groupingBy(SaleOrderItemPO::getOrderId));
        Map<Long, List<SaleOrderPO>> ordersByPoint = orders.stream()
                .collect(Collectors.groupingBy(SaleOrderPO::getPointId));

        int newBatches = 0;
        Map<Long, Integer> skuTotalQty = new LinkedHashMap<>();

        for (Map.Entry<Long, List<SaleOrderPO>> entry : ordersByPoint.entrySet()) {
            Long pointId = entry.getKey();
            List<SaleOrderPO> pointOrders = entry.getValue();

            Map<Long, Integer> skuQty = new LinkedHashMap<>();
            Map<Long, Long> skuAmount = new HashMap<>();
            int itemQty = 0;
            for (SaleOrderPO order : pointOrders) {
                for (SaleOrderItemPO item : itemsByOrder.getOrDefault(order.getId(), List.of())) {
                    skuQty.merge(item.getSkuId(), item.getQuantity(), Integer::sum);
                    skuAmount.merge(item.getSkuId(), item.getItemAmountCent(), Long::sum);
                    itemQty += item.getQuantity();
                }
            }

            PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                    .eq(PickupBatchPO::getSalesDate, salesDate)
                    .eq(PickupBatchPO::getPointId, pointId));
            if (batch == null) {
                batch = new PickupBatchPO();
                batch.setBatchNo("B" + salesDate.format(DAY) + "-" + pointId);
                batch.setSalesDate(salesDate);
                batch.setPointId(pointId);
                batch.setStatus("PURCHASING");
                batch.setClosedAt(LocalDateTime.now());
                batch.setOrderCount(pointOrders.size());
                batch.setItemQty(itemQty);
                batchMapper.insert(batch);
                newBatches++;
            } else {
                batch.setOrderCount(pointOrders.size());
                batch.setItemQty(itemQty);
                batchMapper.updateById(batch);
                // 重算明细：先清后插，保证和最新订单一致
                batchItemMapper.delete(Wrappers.<BatchItemPO>lambdaQuery()
                        .eq(BatchItemPO::getBatchId, batch.getId()));
            }

            for (Map.Entry<Long, Integer> e : skuQty.entrySet()) {
                BatchItemPO bi = new BatchItemPO();
                bi.setBatchId(batch.getId());
                bi.setSkuId(e.getKey());
                bi.setOrderQty(e.getValue());
                bi.setEstAmountCent(skuAmount.getOrDefault(e.getKey(), 0L));
                bi.setShortageQty(0);
                bi.setStatus("NORMAL");
                batchItemMapper.insert(bi);
                skuTotalQty.merge(e.getKey(), e.getValue(), Integer::sum);
            }
        }

        // 采购单：已开始到货就不重建，否则把计划量冲掉会和实收对不上
        boolean hasInbound = hasInbound(salesDate);
        int poCount = 0;
        int poItemCount = 0;
        int replenishPo = 0;
        int replenishItem = 0;
        if (!hasInbound) {
            List<PurchaseOrderPO> old = poMapper.selectList(Wrappers.<PurchaseOrderPO>lambdaQuery()
                    .eq(PurchaseOrderPO::getSalesDate, salesDate));
            for (PurchaseOrderPO po : old) {
                poItemMapper.delete(Wrappers.<PurchaseOrderItemPO>lambdaQuery()
                        .eq(PurchaseOrderItemPO::getPoId, po.getId()));
                poMapper.deleteById(po.getId());
            }
            int[] r = buildPurchaseOrders(salesDate, skuTotalQty);
            poCount = r[0];
            poItemCount = r[1];
        } else {
            // 已开始到货的前提下又有新订单：不能重算原采购单，但必须补采，
            // 否则新订单在这一天永远没有货可收（用户会卡在"加载采购单没有新单"）。
            Map<String, Object> rep = replenishByDate(salesDate);
            replenishPo = ((Number) rep.getOrDefault("poCount", 0)).intValue();
            replenishItem = ((Number) rep.getOrDefault("poItemCount", 0)).intValue();
            poCount = replenishPo;
            poItemCount = replenishItem;
        }

        String message = String.format("订单 %d 笔，批次 %d 个（新增 %d），采购单 %d 张",
                orders.size(), ordersByPoint.size(), newBatches, poCount);
        if (hasInbound) {
            message += replenishPo > 0
                    ? String.format("；已开始到货，原单不重建，按新增需求补采 %d 张（%d 行）",
                    replenishPo, replenishItem)
                    : "；已开始到货，原单不重建，无新增需求";
        }
        log.info("截单完成 salesDate={} {}", salesDate, message);

        return CloseResultVO.builder()
                .salesDate(salesDate)
                .orderCount(orders.size())
                .batchCount(ordersByPoint.size())
                .newBatchCount(newBatches)
                .purchaseOrderCount(poCount)
                .purchaseItemCount(poItemCount)
                .skuCount(skuTotalQty.size())
                .purchaseSkipped(hasInbound)
                .message(message)
                .build();
    }

    private boolean hasInbound(LocalDate salesDate) {
        List<Long> poIds = poMapper.selectList(Wrappers.<PurchaseOrderPO>lambdaQuery()
                        .eq(PurchaseOrderPO::getSalesDate, salesDate))
                .stream().map(PurchaseOrderPO::getId).toList();
        if (poIds.isEmpty()) {
            return false;
        }
        Long cnt = inboundMapper.selectCount(Wrappers.<InboundOrderPO>lambdaQuery()
                .in(InboundOrderPO::getPoId, poIds));
        return cnt != null && cnt > 0;
    }

    /** @return [采购单数, 采购明细行数] */
    private int[] buildPurchaseOrders(LocalDate salesDate, Map<Long, Integer> skuTotalQty) {
        Map<Long, List<Long>> skusBySupplier = new LinkedHashMap<>();
        Map<Long, ProductSkuPO> skuMap = new HashMap<>();
        for (Long skuId : skuTotalQty.keySet()) {
            ProductSkuPO sku = skuMapper.selectById(skuId);
            skuMap.put(skuId, sku);
            skusBySupplier.computeIfAbsent(sku.getSupplierId(), k -> new ArrayList<>()).add(skuId);
        }

        int poCount = 0;
        int poItemCount = 0;
        for (Map.Entry<Long, List<Long>> e : skusBySupplier.entrySet()) {
            Long supplierId = e.getKey();
            SupplierPO supplier = supplierMapper.selectById(supplierId);
            int lossRate = supplier == null || supplier.getLossRate() == null ? 0 : supplier.getLossRate();

            PurchaseOrderPO po = new PurchaseOrderPO();
            po.setPoNo("PO" + salesDate.format(DAY) + "-" + supplierId);
            po.setSalesDate(salesDate);
            po.setSupplierId(supplierId);
            po.setStatus("CREATED");

            long total = 0;
            List<PurchaseOrderItemPO> lines = new ArrayList<>();
            for (Long skuId : e.getValue()) {
                int need = skuTotalQty.get(skuId);
                // 损耗放大：买 100 斤，叶菜实际能用的只有 92 斤
                int planQty = (int) Math.ceil(need * (100 + lossRate) / 100.0);
                long unitCost = skuMap.get(skuId).getPriceCent();
                long amount = unitCost * planQty;
                total += amount;

                PurchaseOrderItemPO pi = new PurchaseOrderItemPO();
                pi.setSkuId(skuId);
                pi.setPlanQty(planQty);
                pi.setActualQty(0);
                pi.setUnitCostCent(unitCost);
                pi.setAmountCent(amount);
                lines.add(pi);
            }
            po.setTotalAmountCent(total);
            poMapper.insert(po);

            for (PurchaseOrderItemPO pi : lines) {
                pi.setPoId(po.getId());
                poItemMapper.insert(pi);
                poItemCount++;
            }
            poCount++;
        }
        return new int[]{poCount, poItemCount};
    }
}
