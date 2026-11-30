package com.freshmart.mapper;

import com.freshmart.fulfillment.vo.SubstituteCandidateVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 缺货替换的候选查询：同品类、价格不高于原商品、**当天真的还有现货**。
 *
 * <p>关于"还有多少"的口径：替换发生在到货之后，能拿来换的是「实收 − 已卖」，
 * 不是「计划 − 已预占」。用计划量算会两头都错——
 * 到货不足时高估（换给用户才发现没货）、到货超量时低估（有货却换不了）。
 */
@Mapper
public interface SubstituteMapper {

    @Select("""
            SELECT s.id            AS skuId,
                   s.name          AS skuName,
                   s.price_cent    AS priceCent,
                   s.est_weight_g  AS estWeightG,
                   COALESCE(have.on_hand, 0) AS availableQty
            FROM product_sku s
            JOIN product_spu p ON p.id = s.spu_id
            JOIN product_spu o ON o.id = #{origSpuId}
            LEFT JOIN (
                SELECT k.sku_id,
                       LEAST(COALESCE(k.plan_qty, 0), COALESCE(r.received, 0))
                       - COALESCE(k.reserved_qty, 0) AS on_hand
                FROM stock_sku k
                LEFT JOIN (
                    SELECT ii.sku_id, SUM(ii.actual_qty) AS received
                    FROM inbound_item ii
                    JOIN inbound_order io ON io.id = ii.inbound_id
                    JOIN purchase_order po ON po.id = io.po_id
                    WHERE po.sales_date = #{salesDate}
                    GROUP BY ii.sku_id
                ) r ON r.sku_id = k.sku_id
                WHERE k.sales_date = #{salesDate}
            ) have ON have.sku_id = s.id
            WHERE s.status = 1 AND p.status = 1
              AND p.category_id = o.category_id
              AND s.id <> #{origSkuId}
              AND s.price_cent <= #{maxPriceCent}
              AND COALESCE(have.on_hand, 0) >= 1
            ORDER BY ABS(s.price_cent - #{maxPriceCent}), s.id
            LIMIT 5
            """)
    List<SubstituteCandidateVO> findCandidates(@Param("origSpuId") Long origSpuId,
                                               @Param("origSkuId") Long origSkuId,
                                               @Param("maxPriceCent") Long maxPriceCent,
                                               @Param("qty") int qty,
                                               @Param("salesDate") LocalDate salesDate);
}
