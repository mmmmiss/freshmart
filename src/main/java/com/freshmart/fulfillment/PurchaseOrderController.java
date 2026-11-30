package com.freshmart.fulfillment;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.vo.PurchaseOrderVO;
import com.freshmart.fulfillment.vo.PurchaseOverviewVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "06b-采购单", description = "按履约日查看采购单")
@RestController
@RequestMapping("/api/admin/purchase-orders")
@RequiredArgsConstructor
public class PurchaseOrderController {

    private final PurchaseOrderQueryService queryService;

    @Operation(summary = "采购单列表")
    @GetMapping
    public Result<List<PurchaseOrderVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        return Result.ok(queryService.list(salesDate));
    }

    @Operation(summary = "采购总览",
            description = "按 SKU 给出「需求 / 已采购 / 已收 / 待收 / 缺口」，用来回答“这个商品到底还差不差”")
    @GetMapping("/overview")
    public Result<List<PurchaseOverviewVO>> overview(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        return Result.ok(queryService.overview(salesDate));
    }
}
