package com.freshmart.catalog;

import com.freshmart.common.Result;
import com.freshmart.domain.vo.CategoryVO;
import com.freshmart.domain.vo.PointVO;
import com.freshmart.domain.vo.ProductItemVO;
import com.freshmart.trade.BusinessCalendar;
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

@Tag(name = "02-商品与自提点", description = "预售商品浏览、类目、自提点")
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
public class CatalogController {

    private final CatalogService catalogService;
    /**
     * 默认履约日必须跟下单用同一个日历。之前这里写的是 {@code LocalDate.now().plusDays(1)}，
     * 23:00 截单之后商品页还按"明天"查库存、下单却按"后天"落单，两边差一天。
     */
    private final BusinessCalendar calendar;

    @Operation(summary = "商品列表", description = "salesDate 默认取当前履约日（23:00 前买明天、之后买后天），返回当日可售量")
    @GetMapping("/products")
    public Result<List<ProductItemVO>> products(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        LocalDate date = (salesDate == null) ? calendar.salesDate() : salesDate;
        return Result.ok(catalogService.listProducts(date, categoryId));
    }

    @Operation(summary = "类目列表")
    @GetMapping("/categories")
    public Result<List<CategoryVO>> categories() {
        return Result.ok(catalogService.listCategories());
    }

    @Operation(summary = "自提点列表")
    @GetMapping("/points")
    public Result<List<PointVO>> points() {
        return Result.ok(catalogService.listPoints());
    }
}
