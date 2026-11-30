package com.freshmart.settlement;

import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.domain.po.AfterSaleOrderPO;
import com.freshmart.settlement.dto.AfterSaleDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "12-售后", description = "用户申请售后、运营审核")
@RestController
@RequiredArgsConstructor
public class AfterSaleController {

    private final AfterSaleService afterSaleService;

    @Operation(summary = "申请售后", description = "订单需已完成/已到达/部分完成")
    @PostMapping("/api/c/after-sales")
    public Result<Map<String, String>> apply(@Valid @RequestBody AfterSaleDTO dto) {
        String asNo = afterSaleService.apply(CurrentUser.id(), dto);
        return Result.ok(Map.of("asNo", asNo));
    }

    @Operation(summary = "我的售后列表")
    @GetMapping("/api/c/after-sales")
    public Result<List<AfterSaleOrderPO>> myList() {
        return Result.ok(afterSaleService.listByUser(CurrentUser.id()));
    }

    @Operation(summary = "售后列表（运营）", description = "带订单号和订单状态，运营不用再查一遍订单")
    @GetMapping("/api/admin/after-sales")
    public Result<List<Map<String, Object>>> adminList(@RequestParam(required = false) String status) {
        return Result.ok(afterSaleService.listAllWithOrder(status));
    }

    @Operation(summary = "审核售后", description = "通过则自动生成退款单")
    @PostMapping("/api/admin/after-sales/{id}/audit")
    public Result<Void> audit(@PathVariable Long id,
                              @RequestParam boolean approved,
                              @RequestParam(required = false) String remark) {
        afterSaleService.audit(id, approved, remark);
        return Result.ok();
    }
}
