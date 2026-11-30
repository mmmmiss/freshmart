package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 商品SPU
 * <p>表：product_spu
 */
@Data
@TableName("product_spu")
public class ProductSpuPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long categoryId;

    private String name;

    private String brand;

    /** 产地 */
    private String origin;

    /** 售卖单位 */
    private String unit;

    private String mainImage;

    private String description;

    /** 1上架 0下架 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
