package com.freshmart.stock.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 排产：运营改某个 SKU 在某履约日的可售上限 */
@Data
public class StockPlanDTO {

    @NotNull(message = "skuId 不能为空")
    private Long skuId;

    /** 计划量（可售上限）。不能小于已经预占的数量 */
    @NotNull(message = "计划量不能为空")
    @Min(value = 0, message = "计划量不能为负")
    private Integer planQty;
}
