package com.freshmart.stock;

import com.freshmart.common.Result;
import com.freshmart.stock.dto.StockPlanDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 库存排产的运维入口。
 * <p>为什么需要手动触发：演示时"明天"的库存如果没生成，全站会显示售罄；
 * 定时任务每天 00:05 才跑一次，总不能等到半夜。
 */
@Tag(name = "14-库存排产", description = "补齐库存行 + 给每个 SKU 定每日可售上限")
@RestController
@RequestMapping("/api/admin/stock")
@RequiredArgsConstructor
public class StockAdminController {

    private final StockInitJob stockInitJob;
    private final StockPlanService planService;

    @Operation(summary = "补齐未来 N 天库存",
            description = "幂等：已存在的 (履约日, SKU) 不会覆盖。返回每天新建的行数")
    @PostMapping("/init")
    public Result<Map<String, Integer>> init(@RequestParam(defaultValue = "3") int days) {
        return Result.ok(stockInitJob.ensureNextDays(days));
    }

    @Operation(summary = "排产列表",
            description = "每个 SKU 的 计划量/已预占/当日需求/上期销量/系统建议值；不传 salesDate 默认查当前履约日")
    @GetMapping("/plans")
    public Result<List<Map<String, Object>>> plans(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        return Result.ok(planService.plans(salesDate));
    }

    @Operation(summary = "保存计划量", description = "计划量不能小于已预占的数量；保存后会清掉 Redis 缓存")
    @PutMapping("/plans")
    public Result<Map<String, Integer>> savePlans(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate,
            @Valid @RequestBody List<StockPlanDTO> items) {
        int saved = planService.save(salesDate, items);
        return Result.ok(Map.of("saved", saved));
    }
}
