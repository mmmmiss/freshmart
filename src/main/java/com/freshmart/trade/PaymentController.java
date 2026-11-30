package com.freshmart.trade;

import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.trade.dto.PayCallbackDTO;
import com.freshmart.trade.vo.PayCreateVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "05-支付", description = "发起支付、模拟渠道回调")
@RestController
@RequestMapping("/api/c/pay")
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;

    @Operation(summary = "发起支付", description = "同一订单重复调用返回同一张支付单（不重复创建）")
    @PostMapping("/{orderNo}")
    public Result<PayCreateVO> create(@PathVariable String orderNo) {
        return Result.ok(paymentService.create(CurrentUser.id(), orderNo));
    }

    @Operation(summary = "模拟支付回调",
            description = "真实项目由渠道异步通知；这里用接口模拟。重复通知幂等，订单已关闭会返回错误")
    @PostMapping("/callback/{channel}")
    public Result<Void> callback(@PathVariable String channel, @Valid @RequestBody PayCallbackDTO dto) {
        paymentService.callback(channel, dto);
        return Result.ok();
    }
}
