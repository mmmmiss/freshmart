package com.freshmart.settlement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AfterSaleDTO {

    @NotBlank(message = "订单号不能为空")
    private String orderNo;

    /** QUALITY 质量问题 / REFUND 仅退款 / SUBSTITUTE 想换货 */
    @NotBlank(message = "售后类型不能为空")
    private String type;

    @NotBlank(message = "请填写原因")
    private String reason;

    /** 申请金额（分），不填默认全额 */
    @NotNull(message = "金额不能为空")
    private Long amountCent;

    /**
     * 幂等键（可选）：前端一次提交动作生成一个，重试复用。
     * 不传也可以——服务端会用「订单+类型+金额+原因」算摘要，同样能挡住连点。
     */
    private String requestId;
}
