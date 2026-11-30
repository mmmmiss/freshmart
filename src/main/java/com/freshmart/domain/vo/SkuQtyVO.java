package com.freshmart.domain.vo;

import lombok.Data;

/** 按 SKU 汇总的数量（需求 / 已采购 / 上期销量），只是给聚合 SQL 用的载体 */
@Data
public class SkuQtyVO {

    private Long skuId;

    private Long qty;
}
