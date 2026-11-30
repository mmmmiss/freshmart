package com.freshmart.fulfillment.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/** 提交称重结果 */
@Data
public class WeighDTO {

    /** 实际称重（克），必须 > 0 */
    @NotNull(message = "实称重量不能为空")
    @Min(value = 1, message = "实称重量必须大于 0")
    @Max(value = 100_000, message = "实称重量异常")
    private Integer actualWeightG;
}
