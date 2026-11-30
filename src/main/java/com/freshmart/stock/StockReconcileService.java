package com.freshmart.stock;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.StockSkuPO;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.StockSkuMapper;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 库存对账（docs/01 §12 的"每日差异扫描"）。
 *
 * <p>库存有三本账，必须每天核一次：
 * <ol>
 *   <li><b>Redis 缓存</b>：下单时 Lua 原子扣减的那份，快但不持久</li>
 *   <li><b>MySQL reserved_qty</b>：预占账本，慢但是真账</li>
 *   <li><b>订单行</b>：业务事实——到底有多少件是要交付的</li>
 * </ol>
 *
 * <p>两类检查：
 * <ul>
 *   <li><b>缓存漂移</b>：Redis ≠ plan − reserved。这类**直接以 DB 为准覆盖**，
 *       因为 DB 是账本，缓存只是加速；不修的话用户会看到错的"可售数量"。</li>
 *   <li><b>预占差异</b>：reserved_qty ≠ 订单侧应占量。这类**只报告不自动改**——
 *       已知原因之一是"缺货退款的行没有释放预占"，如果直接按订单侧改小，
 *       等于凭空放大可售量，可能造成超卖。宁可报出来让人看。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockReconcileService {

    private final StockSkuMapper stockSkuMapper;
    private final StockRedisService stockRedis;
    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final ProductSkuMapper skuMapper;

    /** @return 汇总结果，供日志和手动触发接口使用 */
    public Map<String, Object> reconcile(LocalDate salesDate) {
        List<StockSkuPO> rows = stockSkuMapper.selectList(Wrappers.<StockSkuPO>lambdaQuery()
                .eq(StockSkuPO::getSalesDate, salesDate));
        if (rows.isEmpty()) {
            return Map.of("salesDate", salesDate.toString(), "skuRows", 0,
                    "cacheFixed", 0, "reserveDiffSku", 0, "message", "该履约日没有库存行");
        }

        Map<Long, Integer> expected = expectedReservedBySku(salesDate);

        int cacheFixed = 0;
        List<Map<String, Object>> diffs = new ArrayList<>();
        for (StockSkuPO row : rows) {
            int dbAvailable = Math.max(row.getPlanQty() - row.getReservedQty(), 0);

            // 1) 缓存漂移：以 DB 为准直接覆盖
            Integer cached = stockRedis.peek(salesDate, row.getSkuId());
            if (cached != null && cached != dbAvailable) {
                stockRedis.resetTo(salesDate, row.getSkuId(), dbAvailable);
                cacheFixed++;
                log.warn("库存缓存漂移已修正 salesDate={} sku={} 缓存={} 账本={}",
                        salesDate, row.getSkuId(), cached, dbAvailable);
            }

            // 2) 预占差异：只报告
            int expect = expected.getOrDefault(row.getSkuId(), 0);
            if (expect != row.getReservedQty()) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("skuId", row.getSkuId());
                d.put("reservedQty", row.getReservedQty());
                d.put("expectedQty", expect);
                d.put("diff", row.getReservedQty() - expect);
                diffs.add(d);
            }
        }

        if (!diffs.isEmpty()) {
            log.warn("预占与订单侧不一致 salesDate={} 共 {} 个 SKU：{}", salesDate, diffs.size(), diffs);
        } else if (cacheFixed == 0) {
            log.info("库存对账通过 salesDate={} 共 {} 个 SKU", salesDate, rows.size());
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("salesDate", salesDate.toString());
        r.put("skuRows", rows.size());
        r.put("cacheFixed", cacheFixed);
        r.put("reserveDiffSku", diffs.size());
        r.put("diffs", diffs);
        r.put("message", diffs.isEmpty()
                ? (cacheFixed == 0 ? "三本账一致，无需处理" : "缓存漂移已修正 " + cacheFixed + " 个 SKU")
                : "有 " + diffs.size() + " 个 SKU 的预占与订单侧不一致，请人工核对（常见原因：缺货行未释放预占）");
        return r;
    }

    /**
     * 订单侧"应该占住"的量。
     * <p>正常行算在原 SKU 上；已替换的行算在替代品 SKU 上（货是从替代品出的）；
     * 缺货 / 待替换行不计——它们的货不会交付。
     */
    private Map<Long, Integer> expectedReservedBySku(LocalDate salesDate) {
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, salesDate)
                .notIn(SaleOrderPO::getStatus, List.of(OrderStatus.CANCELLED)));
        Map<Long, Integer> expected = new HashMap<>();
        if (orders.isEmpty()) {
            return expected;
        }
        List<Long> orderIds = orders.stream().map(SaleOrderPO::getId).toList();
        for (SaleOrderItemPO item : itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .in(SaleOrderItemPO::getOrderId, orderIds))) {
            if ("NORMAL".equals(item.getStatus())) {
                expected.merge(item.getSkuId(), item.getQuantity(), Integer::sum);
            } else if ("SUBSTITUTED".equals(item.getStatus()) && item.getSubstituteSkuId() != null) {
                expected.merge(item.getSubstituteSkuId(), item.getQuantity(), Integer::sum);
            }
        }
        return expected;
    }

    /** 给接口用的 SKU 名，避免前端只看到 id */
    public Map<Long, String> skuNames(List<Map<String, Object>> diffs) {
        if (diffs == null || diffs.isEmpty()) {
            return Map.of();
        }
        List<Long> ids = diffs.stream().map(d -> ((Number) d.get("skuId")).longValue()).toList();
        Map<Long, String> names = new HashMap<>();
        skuMapper.selectBatchIds(ids).forEach(s -> names.put(s.getId(), s.getName()));
        return names;
    }
}
