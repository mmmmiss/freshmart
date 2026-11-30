package com.freshmart.trade;

import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.fulfillment.PickupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "10-自提码", description = "用户端获取自提码")
@RestController
@RequestMapping("/api/c")
@RequiredArgsConstructor
public class PickupCodeController {

    private final PickupService pickupService;

    @Operation(summary = "获取自提码", description = "订单到达自提点后才能取，码 10 分钟有效")
    @GetMapping("/orders/{orderNo}/pickup-code")
    public Result<Map<String, Object>> code(@PathVariable String orderNo) {
        return Result.ok(pickupService.generateCode(CurrentUser.id(), orderNo));
    }
}
