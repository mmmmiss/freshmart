package com.freshmart.trade.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** 模拟支付回调（真实场景由渠道异步通知，这里用接口代替） */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PayCallbackDTO {

    @NotBlank(message = "支付单号不能为空")
    private String payNo;

    @NotBlank(message = "渠道流水号不能为空")
    private String tradeNo;
}
