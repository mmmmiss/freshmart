package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 购物车
 * <p>表：cart_item
 */
@Data
@TableName("cart_item")
public class CartItemPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long skuId;

    private Integer quantity;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
