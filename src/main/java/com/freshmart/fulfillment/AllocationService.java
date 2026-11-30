package com.freshmart.fulfillment;

import com.freshmart.common.BizNoGenerator;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.calc.ShortageAllocator;
import com.freshmart.domain.po.BatchItemPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SortingTaskPO;
import com.freshmart.fulfillment.vo.AllocateResultVO;
import com.freshmart.mapper.BatchItemMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SortingTaskMapper;
import com.freshmart.mapper.SubstituteMapper;
import com.freshmart.trade.OrderLogService;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 缺货分配——生鲜项目最核心的一块业务逻辑。
 * <p>规则（docs/01 §7）：到货不足时，按**支付时间**升序分配，先付先得。
 * 没分到的订单行标记 SHORTAGE，按未交付部分生成退款单。
 *
 * <p>为什么不是"平均分"或"按订单金额"：
 * 支付时间最早的用户等待最久，优先满足他，是最符合用户预期的策略；
 * 而且这个顺序是确定性的，事后可以复算，不会出现"为什么他有我没有"的争议。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AllocationService {

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper orderItemMapper;
    private final ProductSkuMapper skuMapper;
    private final RefundRecordMapper refundMapper;
    private final PickupBatchMapper batchMapper;
    private final BatchItemMapper batchItemMapper;
    private final SortingTaskMapper taskMapper;
    private final SubstituteMapper substituteMapper;
    private final OrderLogService orderLogService;

    /**
     * @param actualBySku 每个 SKU 的实际到货量
     */
    @Transactional(rollbackFor = Exception.class)
    public AllocateResultVO allocate(LocalDate salesDate, Map<Long, Integer> actualBySku) {
        // 1. 取出该履约日所有"已支付且还没分拣完成"的订单，**按支付时间升序**（分配顺序的唯一依据）。
        //    注意这里必须包含 SORTING：运营的正常顺序是先截单、再录到货，但也可能先点"生成分拣任务"
        //    （PAID → SORTING）再录实收。早期只认 PAID，于是这种顺序下分配直接空转，
        //    表现为"实收填了 10 件，页面显示实收 0 件、分配 0 件"。
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, salesDate)
                .in(SaleOrderPO::getStatus, List.of(OrderStatus.PAID, OrderStatus.SORTING))
                .orderByAsc(SaleOrderPO::getPayTime)
                .orderByAsc(SaleOrderPO::getId));
        if (orders.isEmpty()) {
            return receivedOnlyResult(salesDate, actualBySku,
                    "该履约日没有可分配的订单（可能都已取消或已完成）");
        }

        Map<Long, Integer> orderRank = new HashMap<>();
        Map<Long, SaleOrderPO> orderById = new HashMap<>();
        for (int i = 0; i < orders.size(); i++) {
            orderRank.put(orders.get(i).getId(), i);
            orderById.put(orders.get(i).getId(), orders.get(i));
        }

        // 只有 NORMAL 的行参与分配。缺货行已经退过款、待替换/已替换行的货要从替代 SKU 出，
        // 它们都不该再算进"这个 SKU 还要多少件"。
        // 早期只排除了 SHORTAGE，结果每重跑一次分配，确认过的替换就被打回"待替换"，
        // 运营会看到同一个替换反复出现，点一次就重复扣一次替代品库存。
        List<SaleOrderItemPO> items = orderItemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                        .in(SaleOrderItemPO::getOrderId, orderRank.keySet()))
                .stream()
                .filter(i -> "NORMAL".equals(i.getStatus()))
                .toList();
        // 同一个 SKU 的订单行，按所属订单的支付顺序排列
        Map<Long, List<SaleOrderItemPO>> itemsBySku = items.stream()
                .collect(Collectors.groupingBy(SaleOrderItemPO::getSkuId));
        itemsBySku.values().forEach(list -> list.sort(
                Comparator.comparingInt(i -> orderRank.getOrDefault(i.getOrderId(), Integer.MAX_VALUE))));

        Map<Long, ProductSkuPO> skuMap = new HashMap<>();
        skuMapper.selectBatchIds(actualBySku.keySet()).forEach(s -> skuMap.put(s.getId(), s));

        List<AllocateResultVO.SkuDetail> details = new ArrayList<>();
        // (pointId, skuId) -> 缺货件数，用于回写 batch_item
        Map<String, Integer> shortageByPointSku = new LinkedHashMap<>();
        List<Long> shortageOrderIds = new ArrayList<>();
        int refundCount = 0;
        long refundTotal = 0;
        int allocatedTotal = 0;
        int shortageTotal = 0;
        int receivedTotal = 0;
        int substituteLines = 0;
        int substituteQty = 0;

        for (Map.Entry<Long, Integer> e : actualBySku.entrySet()) {
            Long skuId = e.getKey();
            int actual = Math.max(e.getValue(), 0);
            receivedTotal += actual;

            List<SaleOrderItemPO> skuItems = itemsBySku.getOrDefault(skuId, List.of());
            // 「先付先得、部分满足」的规则交给纯函数，便于单测（ShortageAllocatorTest）。
            // 需求顺序已由 SQL 的 order by pay_time 保证，这里不再排序。
            List<ShortageAllocator.Demand> demands = skuItems.stream()
                    .map(i -> new ShortageAllocator.Demand(i.getId(), i.getQuantity(), i.getUnitPriceCent()))
                    .toList();
            ShortageAllocator.Result result = ShortageAllocator.allocate(actual, demands);

            for (int idx = 0; idx < skuItems.size(); idx++) {
                ShortageAllocator.Line line = result.lines().get(idx);
                if (!line.hasShortage()) {
                    continue;
                }
                SaleOrderItemPO original = skuItems.get(idx);
                SaleOrderPO order = orderById.get(original.getOrderId());

                // 部分满足（比如订 2 件只到 1 件）：先拆成「分到的」+「缺的」两行。
                // 不拆的话整行只能标一个状态，分到的那件会跟着缺货一起消失。
                SaleOrderItemPO shortRow = line.allocatedQty() > 0
                        ? splitPartialLine(original, line)
                        : original;

                // 用户接受等价替换 + 有候选 → 转「待替换」，先不退款，等运营确认
                Long suggested = suggestSubstitute(shortRow, order, line.shortageQty());
                if (suggested != null) {
                    SaleOrderItemPO pending = new SaleOrderItemPO();
                    pending.setId(shortRow.getId());
                    pending.setStatus(SubstituteService.PENDING);
                    pending.setSubstituteSkuId(suggested);
                    orderItemMapper.updateById(pending);

                    skipSortingTask(shortRow.getId());
                    substituteLines++;
                    substituteQty += line.shortageQty();
                    shortageByPointSku.merge(order.getPointId() + ":" + skuId, line.shortageQty(), Integer::sum);
                    if (!shortageOrderIds.contains(order.getId())) {
                        shortageOrderIds.add(order.getId());
                    }
                    continue;
                }

                SaleOrderItemPO update = new SaleOrderItemPO();
                update.setId(shortRow.getId());
                update.setStatus("SHORTAGE");
                update.setRefundCent(shortRow.getRefundCent() == null
                        ? line.refundCent()
                        : shortRow.getRefundCent() + line.refundCent());
                orderItemMapper.updateById(update);

                createRefund(order, shortRow, line.shortageQty(), line.refundCent());
                skipSortingTask(shortRow.getId());
                // 只有真正落到"退款"的行才计入退款单数；转去等价替换的行先不退款
                refundCount++;
                refundTotal += line.refundCent();

                shortageByPointSku.merge(order.getPointId() + ":" + skuId, line.shortageQty(), Integer::sum);
                if (!shortageOrderIds.contains(order.getId())) {
                    shortageOrderIds.add(order.getId());
                }
            }

            allocatedTotal += result.allocatedQty();
            shortageTotal += result.shortageQty();

            AllocateResultVO.SkuDetail d = new AllocateResultVO.SkuDetail();
            d.setSkuId(skuId);
            d.setSkuName(skuMap.containsKey(skuId) ? skuMap.get(skuId).getName() : "");
            d.setActualQty(e.getValue());
            d.setAllocatedQty(result.allocatedQty());
            d.setShortageQty(result.shortageQty());
            details.add(d);
        }

        // 2. 回写批次缺货量
        writeBackBatchShortage(salesDate, shortageByPointSku);

        // 3. 整单全部缺货 → 订单取消（该退的钱在行级退款单里已经算过）
        List<String> cancelled = cancelFullyShortOrders(salesDate, shortageOrderIds);

        log.info("缺货分配完成 salesDate={} 实收={} 分配={} 缺货={} 退款单={}",
                salesDate, receivedTotal, allocatedTotal, shortageTotal, refundCount);

        return AllocateResultVO.builder()
                .receivedQty(receivedTotal)
                .allocatedQty(allocatedTotal)
                .shortageQty(shortageTotal)
                .shortageLines(refundCount + substituteLines)
                .refundCount(refundCount)
                .refundAmountCent(refundTotal)
                .cancelledOrders(cancelled)
                .details(details)
                .orderCount(orders.size())
                .substituteLines(substituteLines)
                .substituteQty(substituteQty)
                .message(substituteLines > 0
                        ? "已按支付时间先到先得完成分配；有 " + substituteLines + " 行可等价替换，去「到货验收」页处理"
                        : "已按支付时间先到先得完成分配")
                .build();
    }

    /**
     * 找到候选替代品就返回建议的 SKU id；没有候选返回 null。
     *
     * <p>早期这里先看 {@code accept_substitute}（下单时勾没勾"接受替换"），
     * 现在缺货处理改成用户三选一，勾不勾都不再决定什么——
     * 候选只用来在缺货卡片上给用户挑，要不要换由用户自己点。
     */
    private Long suggestSubstitute(SaleOrderItemPO item, SaleOrderPO order, int shortQty) {
        ProductSkuPO orig = skuMapper.selectById(item.getSkuId());
        if (orig == null) {
            return null;
        }
        var candidates = substituteMapper.findCandidates(orig.getSpuId(), orig.getId(),
                item.getUnitPriceCent(), shortQty, order.getSalesDate());
        return candidates.isEmpty() ? null : candidates.get(0).getSkuId();
    }

    /**
     * 一行只分到一部分（比如订 2 件只到 1 件）：拆成「分到的」+「缺的」两行。
     *
     * <p>为什么必须拆：一行只能有一个状态。不拆的话，标成缺货 → 分到的那件没人拣；
     * 标成正常 → 缺的那部分退不了钱。拆开以后两件事互不干扰。
     *
     * @return 新插入的「缺货行」，状态先置 NORMAL，由调用方改成 SHORTAGE 或「待替换」
     */
    private SaleOrderItemPO splitPartialLine(SaleOrderItemPO original, ShortageAllocator.Line line) {
        int allocQty = line.allocatedQty();
        int shortQty = line.shortageQty();
        int totalQty = original.getQuantity();
        int unitWeight = totalQty > 0 ? original.getEstWeightG() / totalQty : 0;
        long unitPrice = original.getUnitPriceCent();

        // 1) 原行只保留分到的那几件；分拣任务继续挂在原行上，只改件数
        SaleOrderItemPO keep = new SaleOrderItemPO();
        keep.setId(original.getId());
        keep.setQuantity(allocQty);
        keep.setItemAmountCent(unitPrice * allocQty);
        keep.setEstWeightG(unitWeight * allocQty);
        orderItemMapper.updateById(keep);
        taskMapper.update(null, Wrappers.<SortingTaskPO>lambdaUpdate()
                .set(SortingTaskPO::getPlanQty, allocQty)
                .eq(SortingTaskPO::getOrderItemId, original.getId()));

        // 2) 缺的那几件拆成独立一行
        SaleOrderItemPO rest = new SaleOrderItemPO();
        rest.setOrderId(original.getOrderId());
        rest.setSkuId(original.getSkuId());
        rest.setSkuName(original.getSkuName());
        rest.setUnitPriceCent(unitPrice);
        rest.setQuantity(shortQty);
        rest.setEstWeightG(unitWeight * shortQty);
        rest.setItemAmountCent(unitPrice * shortQty);
        rest.setRefundCent(0L);
        rest.setStatus("NORMAL");
        orderItemMapper.insert(rest);

        log.info("部分满足拆分 orderItem={} 分到 {} 件 / 缺 {} 件 → 新行 {}",
                original.getId(), allocQty, shortQty, rest.getId());
        return rest;
    }

    /** 缺货/待替换的行，对应的分拣任务作废，否则分拣页会让人去拣不存在的货 */
    private void skipSortingTask(Long orderItemId) {
        int skipped = taskMapper.update(null, Wrappers.<SortingTaskPO>lambdaUpdate()
                .set(SortingTaskPO::getStatus, "SKIPPED")
                .eq(SortingTaskPO::getOrderItemId, orderItemId)
                .ne(SortingTaskPO::getStatus, "DONE"));
        if (skipped > 0) {
            log.info("订单行 {} 的分拣任务已作废 {} 个", orderItemId, skipped);
        }
    }

    private void createRefund(SaleOrderPO order, SaleOrderItemPO item, int shortQty, long refundCent) {
        RefundRecordPO refund = new RefundRecordPO();
        refund.setRefundNo(BizNoGenerator.next("RF"));
        refund.setOrderId(order.getId());
        refund.setSourceType("SHORTAGE");
        refund.setSourceNo(order.getOrderNo() + ":" + item.getId());
        refund.setAmountCent(refundCent);
        refund.setStatus("INIT");
        refund.setRemark("缺货退款 sku=" + item.getSkuName() + " 缺 " + shortQty + " 件");
        try {
            refundMapper.insert(refund);
        } catch (DuplicateKeyException ex) {
            log.info("该订单行已生成过缺货退款，忽略 orderNo={} itemId={}", order.getOrderNo(), item.getId());
        }
    }

    private void writeBackBatchShortage(LocalDate salesDate, Map<String, Integer> shortageByPointSku) {
        if (shortageByPointSku.isEmpty()) {
            return;
        }
        Map<Long, Long> batchIdByPoint = batchMapper.selectList(Wrappers.<PickupBatchPO>lambdaQuery()
                        .eq(PickupBatchPO::getSalesDate, salesDate))
                .stream().collect(Collectors.toMap(PickupBatchPO::getPointId, PickupBatchPO::getId));

        shortageByPointSku.forEach((key, qty) -> {
            String[] parts = key.split(":");
            Long pointId = Long.valueOf(parts[0]);
            Long skuId = Long.valueOf(parts[1]);
            Long batchId = batchIdByPoint.get(pointId);
            if (batchId == null) {
                return;
            }
            BatchItemPO bi = batchItemMapper.selectOne(Wrappers.<BatchItemPO>lambdaQuery()
                    .eq(BatchItemPO::getBatchId, batchId)
                    .eq(BatchItemPO::getSkuId, skuId));
            if (bi != null) {
                bi.setShortageQty(qty);
                batchItemMapper.updateById(bi);
            }
        });
    }

    /** 订单里所有行都缺货 → 没有任何东西可送，直接取消 */
    private List<String> cancelFullyShortOrders(LocalDate salesDate, List<Long> candidateOrderIds) {
        List<String> cancelled = new ArrayList<>();
        for (Long orderId : candidateOrderIds) {
            List<SaleOrderItemPO> all = orderItemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                    .eq(SaleOrderItemPO::getOrderId, orderId));
            boolean allShortage = !all.isEmpty() && all.stream().allMatch(i -> "SHORTAGE".equals(i.getStatus()));
            if (!allShortage) {
                continue;
            }
            int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                    .set(SaleOrderPO::getStatus, OrderStatus.CANCELLED)
                    .eq(SaleOrderPO::getId, orderId)
                    .in(SaleOrderPO::getStatus, List.of(OrderStatus.PAID, OrderStatus.SORTING)));
            if (rows == 1) {
                SaleOrderPO order = orderMapper.selectById(orderId);
                orderLogService.record(orderId, OrderStatus.PAID, OrderStatus.CANCELLED,
                        "SYSTEM", "到货不足，全部缺货，订单取消并全额退款");
                cancelled.add(order.getOrderNo());
            }
        }
        return cancelled;
    }

    /**
     * 没有可分配订单时的返回：**实收量必须照实回显**，明细也要列出来。
     * <p>早期这里直接返回全 0，运营录完 10 件看到"实收 0 件"，以为没生效又录一遍——
     * 数据是对的，页面在骗人。
     */
    private AllocateResultVO receivedOnlyResult(LocalDate salesDate, Map<Long, Integer> actualBySku, String message) {
        Map<Long, ProductSkuPO> skuMap = new HashMap<>();
        if (!actualBySku.isEmpty()) {
            skuMapper.selectBatchIds(actualBySku.keySet()).forEach(s -> skuMap.put(s.getId(), s));
        }
        List<AllocateResultVO.SkuDetail> details = new ArrayList<>();
        int received = 0;
        for (Map.Entry<Long, Integer> e : actualBySku.entrySet()) {
            int actual = Math.max(e.getValue(), 0);
            received += actual;
            AllocateResultVO.SkuDetail d = new AllocateResultVO.SkuDetail();
            d.setSkuId(e.getKey());
            d.setSkuName(skuMap.containsKey(e.getKey()) ? skuMap.get(e.getKey()).getName() : "");
            d.setActualQty(e.getValue());
            d.setAllocatedQty(0);
            d.setShortageQty(0);
            details.add(d);
        }
        log.warn("分配空转 salesDate={} 实收={} 原因={}", salesDate, received, message);
        return AllocateResultVO.builder()
                .receivedQty(received).allocatedQty(0).shortageQty(0)
                .shortageLines(0).refundCount(0).refundAmountCent(0)
                .cancelledOrders(List.of()).details(details).orderCount(0)
                .message(message)
                .build();
    }
}
