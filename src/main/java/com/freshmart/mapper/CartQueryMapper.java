package com.freshmart.mapper;

import com.freshmart.cart.vo.CartItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface CartQueryMapper {

    @Select("""
            SELECT c.sku_id      AS skuId,
                   s.name        AS skuName,
                   p.main_image  AS mainImage,
                   s.est_weight_g AS estWeightG,
                   s.price_cent  AS priceCent,
                   c.quantity    AS quantity,
                   s.price_cent * c.quantity AS amountCent,
                   COALESCE(k.plan_qty - k.reserved_qty, 0) AS availableQty
            FROM cart_item c
            JOIN product_sku s ON s.id = c.sku_id
            JOIN product_spu p ON p.id = s.spu_id
            LEFT JOIN stock_sku k ON k.sku_id = s.id AND k.sales_date = #{salesDate}
            WHERE c.user_id = #{userId}
            ORDER BY c.created_at DESC
            """)
    List<CartItemVO> listByUser(@Param("userId") Long userId, @Param("salesDate") LocalDate salesDate);
}
