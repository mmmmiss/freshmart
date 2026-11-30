package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/**
 * 采购单明细
 * <p>表：purchase_order_item
 */
@Data
@TableName("purchase_order_item")
public class PurchaseOrderItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long poId;

    private Long skuId;

    /** 计划采购量 = 预占量*(1+损耗率) */
    private Integer planQty;

    /** 实到量 */
    private Integer actualQty;

    private Long unitCostCent;

    private Long amountCent;

}
