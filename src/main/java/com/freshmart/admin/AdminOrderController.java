package com.freshmart.admin;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.vo.AdminOrderVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@Tag(name = "15-运营订单", description = "按履约日/自提点查全部订单，含购买人与商品明细")
@RestController
@RequestMapping("/api/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {

    private final AdminOrderQueryService queryService;

    @Operation(summary = "订单列表", description = "不传 salesDate 默认查当前可下单的履约日")
    @GetMapping
    public Result<List<AdminOrderVO>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate,
            @RequestParam(required = false) Long pointId,
            @RequestParam(required = false) String status) {
        return Result.ok(queryService.list(salesDate, pointId, status));
    }

    @Operation(summary = "订单详情", description = "含购买人、自提点地址、商品明细（缺货/称重/退款）与状态流转记录")
    @GetMapping("/{orderNo}")
    public Result<AdminOrderVO> detail(@PathVariable String orderNo) {
        return Result.ok(queryService.detail(orderNo));
    }
}
