package com.freshmart.fulfillment.vo;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/** 缺货分配结果 */
@Data
@Builder
public class AllocateResultVO {

    /** 实收总量 */
    private int receivedQty;
    /** 成功分配出去的件数 */
    private int allocatedQty;
    /** 缺货件数 */
    private int shortageQty;
    /** 产生缺货的订单行数 */
    private int shortageLines;
    /** 自动生成的退款单数量 */
    private int refundCount;
    /** 退款总额（分） */
    private long refundAmountCent;
    /** 因全部缺货被取消的订单号 */
    private List<String> cancelledOrders;
    /** 每个 SKU 的明细 */
    private List<SkuDetail> details;
    /** 给运营看的一句话说明：为什么分配了 0 件 */
    private String message;
    /** 参与分配的订单数 */
    private int orderCount;
    /** 转入「待替换」的行数（用户勾了接受等价替换且有候选） */
    private int substituteLines;
    /** 待替换的件数 */
    private int substituteQty;

    @Data
    public static class SkuDetail {
        private Long skuId;
        private String skuName;
        private int actualQty;
        private int allocatedQty;
        private int shortageQty;
    }
}
