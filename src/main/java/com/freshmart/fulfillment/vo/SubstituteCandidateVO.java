package com.freshmart.fulfillment.vo;

import lombok.Data;

/** 可替换的候选 SKU（同品类、价格不高于原商品、当日可售足够） */
@Data
public class SubstituteCandidateVO {

    private Long skuId;
    private String skuName;
    private Long priceCent;
    private Integer estWeightG;
    private Integer availableQty;
}
