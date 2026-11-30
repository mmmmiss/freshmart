package com.freshmart.domain.vo;

import lombok.Data;

/** 商品列表项：含当日真实可售量（plan_qty - reserved_qty） */
@Data
public class ProductItemVO {

    private Long skuId;
    private Long spuId;
    private String spuName;
    private String skuName;
    private Integer estWeightG;
    /** 售价（分） */
    private Long priceCent;
    /** 可售数量 */
    private Integer availableQty;
    private String mainImage;
    private String categoryName;
}
