package com.freshmart.admin;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.AutoSignJob;
import com.freshmart.stock.StockReconcileJob;
import com.freshmart.stock.StockReconcileService;
import com.freshmart.trade.OrderTimeoutJob;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运维接口：定时任务的手动触发口。
 * <p>为什么需要：演示时"等 15 分钟 / 等到第二天零点"不现实，需要能立刻验证链路。
 */
@Tag(name = "09-运维", description = "手动触发定时任务")
@RestController
@RequestMapping("/api/admin/jobs")
@RequiredArgsConstructor
public class AdminJobController {

    private final OrderTimeoutJob orderTimeoutJob;
    private final StockReconcileService stockReconcileService;
    private final StockReconcileJob stockReconcileJob;
    private final AutoSignJob autoSignJob;

    @Operation(summary = "手动执行超时关单", description = "扫描 PENDING_PAY 且已过期的订单，关单并释放库存；与 30 秒定时任务共用一把锁")
    @PostMapping("/close-expired")
    public Result<Map<String, Integer>> closeExpired(@RequestParam(defaultValue = "200") int limit) {
        int closed = orderTimeoutJob.doCloseExpired(limit);
        if (closed < 0) {
            return Result.ok(Map.of("closed", 0, "skipped", 1));
        }
        return Result.ok(Map.of("closed", closed, "skipped", 0));
    }

    @Operation(summary = "手动执行库存对账",
            description = "对比 Redis 缓存 / reserved_qty 账本 / 订单行三本账；缓存漂移自动修，预占差异只报告")
    @PostMapping("/stock-reconcile")
    public Result<Map<String, Object>> stockReconcile(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        LocalDate date = salesDate == null ? LocalDate.now() : salesDate;
        Map<String, Object> r = stockReconcileJob.runFor(date);
        if (r == null) {
            // 定时任务正好在跑：不重复对账，如实告诉运营
            return Result.ok(Map.of("skipped", true, "message", "该履约日的对账正在执行，请稍后看结果"));
        }
        // 把 SKU 名补上，运营看得懂
        Object diffs = r.get("diffs");
        if (diffs instanceof java.util.List<?> list && !list.isEmpty()) {
            @SuppressWarnings("unchecked")
            java.util.List<Map<String, Object>> rows = (java.util.List<Map<String, Object>>) diffs;
            Map<Long, String> names = stockReconcileService.skuNames(rows);
            rows.forEach(d -> d.put("skuName",
                    names.getOrDefault(((Number) d.get("skuId")).longValue(), "")));
        }
        return Result.ok(r);
    }

    @Operation(summary = "手动执行自提超时自动签收",
            description = "把 salesDate ≤ before（默认昨天）且仍在「已到自提点」的订单代收完成")
    @PostMapping("/auto-sign")
    public Result<Map<String, Object>> autoSign(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate before) {
        LocalDate date = before == null ? LocalDate.now().minusDays(1) : before;
        int n = autoSignJob.rescue(date);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("before", date.toString());
        r.put("signed", Math.max(n, 0));
        r.put("skipped", n < 0);
        return Result.ok(r);
    }
}
