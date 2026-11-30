package com.freshmart.fulfillment.vo;

import lombok.Data;

/**
 * 采购总览的一行：某个 SKU 在这一天"要多少 / 买了多少 / 到了多少"。
 *
 * <p>为什么要这张表：采购单是按「履约日 × 供应商」的整日总量建的，跟某一笔订单没有对应关系。
 * 运营想问的其实是"这个商品到底还差不差"，只有把三个口径摆在一起才看得出来。
 */
@Data
public class PurchaseOverviewVO {

    private Long skuId;
    private String skuName;

    /** 还需要交付的件数（订单行 NORMAL） */
    private Integer demandQty;

    /** 已下单的采购量（含补采各轮） */
    private Integer purchasedQty;

    /** 已验收的实收量 */
    private Integer receivedQty;

    /** 已采购但还没验收的量 = purchased − received */
    private Integer pendingQty;

    /** 采购 − 需求：正数说明买多了，负数说明还差 */
    private Integer gapQty;

    /** 一句话结论，给运营看 */
    private String hint;
}
