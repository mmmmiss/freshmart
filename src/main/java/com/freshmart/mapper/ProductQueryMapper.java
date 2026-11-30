package com.freshmart.mapper;

import com.freshmart.domain.vo.ProductItemVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 跨表查询（商品 + 日库存），用注解 SQL 而不是 XML，方便面试时直接看。
 * <p>可售量 = plan_qty - reserved_qty；当天没有库存行时按 0 处理（LEFT JOIN + COALESCE）。
 */
@Mapper
public interface ProductQueryMapper {

    @Select("""
            <script>
            SELECT s.id            AS skuId,
                   s.spu_id        AS spuId,
                   p.name          AS spuName,
                   s.name          AS skuName,
                   s.est_weight_g  AS estWeightG,
                   s.price_cent    AS priceCent,
                   COALESCE(k.plan_qty - k.reserved_qty, 0) AS availableQty,
                   p.main_image    AS mainImage,
                   c.name          AS categoryName
            FROM product_sku s
            JOIN product_spu p ON p.id = s.spu_id
            JOIN category c    ON c.id = p.category_id
            LEFT JOIN stock_sku k ON k.sku_id = s.id AND k.sales_date = #{salesDate}
            WHERE s.status = 1 AND p.status = 1
            <if test="categoryId != null">
                AND p.category_id IN (
                    SELECT id FROM category WHERE id = #{categoryId} OR parent_id = #{categoryId}
                )
            </if>
            ORDER BY c.sort, s.sort, s.id
            </script>
            """)
    List<ProductItemVO> listProducts(@Param("salesDate") LocalDate salesDate,
                                     @Param("categoryId") Long categoryId);
}
