package com.freshmart.cart.vo;

import lombok.Data;

/** 购物车行：商品信息 + 数量 + 当日可售量 + 小计 */
@Data
public class CartItemVO {

    private Long skuId;
    private String skuName;
    private String mainImage;
    private Integer estWeightG;
    /** 单价（分） */
    private Long priceCent;
    private Integer quantity;
    /** 小计（分） */
    private Long amountCent;
    /** 当日可售，0 表示售罄 */
    private Integer availableQty;
}
