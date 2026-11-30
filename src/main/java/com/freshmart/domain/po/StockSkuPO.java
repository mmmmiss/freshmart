package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 日库存（可售量 = plan_qty - reserved_qty）
 * <p>表：stock_sku
 */
@Data
@TableName("stock_sku")
public class StockSkuPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 按履约日维度库存 */
    private LocalDate salesDate;

    private Long skuId;

    /** 计划量（可售上限） */
    private Integer planQty;

    /** 已预占 */
    private Integer reservedQty;

    /** 实际到货 */
    private Integer inboundQty;

    /** 已分拣 */
    private Integer sortedQty;

    /** 已签收 */
    private Integer soldQty;

    @Version
    private Integer version;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
