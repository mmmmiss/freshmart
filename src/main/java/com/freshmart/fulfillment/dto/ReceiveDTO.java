package com.freshmart.fulfillment.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/** 录入实收：某个 SKU 实际到了多少 */
@Data
public class ReceiveDTO {

    @NotEmpty(message = "至少要录入一行")
    @Valid
    private List<Item> items;

    @Data
    public static class Item {
        @NotNull(message = "SKU 不能为空")
        private Long skuId;

        @NotNull(message = "实收数量不能为空")
        @Min(value = 0, message = "实收数量不能为负")
        private Integer actualQty;

        private String remark;
    }
}
