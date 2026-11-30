package com.freshmart.fulfillment;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.dto.DriverDTO;
import com.freshmart.fulfillment.dto.PickupVerifyDTO;
import com.freshmart.fulfillment.vo.DeliveryVO;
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

@Tag(name = "09-配送与自提", description = "配送单调度、发车到达、自提码核销")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class DeliveryController {

    private final DeliveryService deliveryService;
    private final PickupService pickupService;

    @Operation(summary = "按批次创建配送单")
    @PostMapping("/deliveries")
    public Result<DeliveryVO> create(@RequestParam Long batchId) {
        return Result.ok(deliveryService.create(batchId));
    }

    @Operation(summary = "配送单列表")
    @GetMapping("/deliveries")
    public Result<List<DeliveryVO>> list(@RequestParam(required = false) Long batchId) {
        return Result.ok(deliveryService.list(batchId));
    }

    @Operation(summary = "派单")
    @PostMapping("/deliveries/{id}/assign")
    public Result<DeliveryVO> assign(@PathVariable Long id, @Valid @RequestBody DriverDTO dto) {
        return Result.ok(deliveryService.assign(id, dto));
    }

    @Operation(summary = "发车", description = "配送单进入运输中，同点订单 SORTED → DELIVERING")
    @PostMapping("/deliveries/{id}/depart")
    public Result<DeliveryVO> depart(@PathVariable Long id) {
        return Result.ok(deliveryService.depart(id));
    }

    @Operation(summary = "到达自提点", description = "订单 DELIVERING → ARRIVED")
    @PostMapping("/deliveries/{id}/arrive")
    public Result<DeliveryVO> arrive(@PathVariable Long id) {
        return Result.ok(deliveryService.arrive(id));
    }

    @Operation(summary = "配送异常",
            description = "这趟送不到，但货没丢没坏（车辆故障/交通管制/雨雪/司机请假/超载分车）")
    @PostMapping("/deliveries/{id}/exception")
    public Result<DeliveryVO> exception(@PathVariable Long id, @RequestParam String remark) {
        return Result.ok(deliveryService.exception(id, remark));
    }

    @Operation(summary = "改派", description = "换一个师傅/车继续送。货没丢没坏的前提下改派是安全的，"
            + "订单状态不变；在途单要先标记异常再改派")
    @PostMapping("/deliveries/{id}/reassign")
    public Result<DeliveryVO> reassign(@PathVariable Long id,
                                      @Valid @RequestBody DriverDTO dto,
                                      @RequestParam(required = false) String reason) {
        return Result.ok(deliveryService.reassign(id, dto, reason));
    }

    @Operation(summary = "自提核销", description = "校验 6 位码 → 订单完成，全部核销后配送单自动签收")
    @PostMapping("/pickup/verify")
    public Result<Void> verify(@Valid @RequestBody PickupVerifyDTO dto) {
        pickupService.verify(dto);
        return Result.ok();
    }
}
