package com.freshmart.trade.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
public class CreateOrderDTO {

    /** 自提点（一单只能一个点） */
    @NotNull(message = "请选择自提点")
    private Long pointId;

    /** 幂等键：前端生成 UUID，重复提交返回同一张订单 */
    @NotBlank(message = "缺少幂等键 requestId")
    private String requestId;

    private String remark;

    @NotEmpty(message = "订单不能为空")
    @Valid
    private List<CreateOrderItemDTO> items;
}
