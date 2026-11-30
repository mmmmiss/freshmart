package com.freshmart.fulfillment;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.dto.ReceiveDTO;
import com.freshmart.fulfillment.vo.AllocateResultVO;
import com.freshmart.fulfillment.vo.InboundVO;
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

@Tag(name = "07-到货验收", description = "按采购单点收，实收不足时按支付时间分配并生成缺货退款")
@RestController
@RequestMapping("/api/admin/inbound")
@RequiredArgsConstructor
public class InboundController {

    private final InboundService inboundService;

    @Operation(summary = "创建到货单", description = "按采购单预填应收数量，一张采购单只能创建一次")
    @PostMapping
    public Result<InboundVO> create(@RequestParam Long poId) {
        return Result.ok(inboundService.create(poId));
    }

    @Operation(summary = "按已录入的实收量重跑分配", description = "幂等；用于修正早期版本分配空转的数据")
    @PostMapping("/{id}/reallocate")
    public Result<AllocateResultVO> reallocate(@PathVariable Long id) {
        return Result.ok(inboundService.reallocate(id));
    }

    @Operation(summary = "到货单详情")
    @GetMapping("/{id}")
    public Result<InboundVO> detail(@PathVariable Long id) {
        return Result.ok(inboundService.detail(id));
    }

    @Operation(summary = "录入实收并触发缺货分配",
            description = "实收 < 需求时，按支付时间先到先得；未分到的订单行标记 SHORTAGE 并生成退款单")
    @PostMapping("/{id}/receive")
    public Result<AllocateResultVO> receive(@PathVariable Long id, @Valid @RequestBody ReceiveDTO dto) {
        return Result.ok(inboundService.receive(id, dto));
    }
}
