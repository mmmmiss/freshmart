package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 商品SKU
 * <p>表：product_sku
 */
@Data
@TableName("product_sku")
public class ProductSkuPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long spuId;

    /** 规格名，如 五花肉500g */
    private String name;

    /** 规格描述 */
    private String spec;

    /** 标称重量(克)，称重差异以此为基准 W0 */
    private Integer estWeightG;

    /** 售价(分)/份 */
    private Long priceCent;

    private Long supplierId;

    private Integer sort;

    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
