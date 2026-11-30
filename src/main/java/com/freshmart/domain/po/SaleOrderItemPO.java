package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 订单行（部分履约的最小单位）
 * <p>表：sale_order_item
 */
@Data
@TableName("sale_order_item")
public class SaleOrderItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long orderId;

    private Long skuId;

    /** 下单快照 */
    private String skuName;

    private Long unitPriceCent;

    private Integer quantity;

    /** 标称重量合计 W0 */
    private Integer estWeightG;

    /** 称重后回填 W1 */
    private Integer actualWeightG;

    private Long itemAmountCent;

    private Long refundCent;

    /** NORMAL/SHORTAGE/SUBSTITUTED/TO_SUBSTITUTE/RESHIPPED */
    private String status;

    /** 已补发次数（上限 1：再缺就只能退款，不能无限往后挪） */
    private Integer reshipCount;

    /** 替换后的 SKU */
    private Long substituteSkuId;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
