package com.freshmart.fulfillment.vo;

import lombok.Builder;
import lombok.Data;

/** 一次称重的判定结果 */
@Data
@Builder
public class WeighResultVO {

    private Long taskId;
    private String taskNo;
    private String skuName;
    /** 标称重量 W0 */
    private Integer estWeightG;
    /** 实称重量 W1 */
    private Integer actualWeightG;
    /** 差值 = W1 - W0 */
    private Integer diffG;
    /** 差异率（万分比，-1000 = -10%） */
    private Integer diffRateBp;
    /** 处理动作：NONE / REFUND / OVER / MANUAL */
    private String action;
    /** 退款金额（分） */
    private Long refundCent;
    /** 给操作员看的说明 */
    private String message;
    /** 关联退款单号（有退款时才有） */
    private String refundNo;
}
