package com.freshmart.cart.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class CartUpdateDTO {

    @NotNull(message = "数量不能为空")
    @Min(value = 0, message = "数量不能为负")
    @Max(value = 99, message = "单次最多 99 份")
    private Integer quantity;
}
