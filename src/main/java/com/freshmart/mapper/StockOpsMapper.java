package com.freshmart.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;

/**
 * 日库存的 DB 侧操作（原子 UPDATE，不用先查后改，避免并发覆盖）。
 */
@Mapper
public interface StockOpsMapper {

    @Select("""
            SELECT plan_qty - reserved_qty
            FROM stock_sku
            WHERE sales_date = #{salesDate} AND sku_id = #{skuId}
            """)
    Integer selectAvailable(@Param("salesDate") LocalDate salesDate, @Param("skuId") Long skuId);

    /**
     * 实际还能拿多少现货：到货之后，"可售"就不再是 plan − reserved 了，
     * 而是「实收 − 已卖」。到货不足会高估、到货超量会低估，两个方向都错。
     * <p>只算已提交（DONE）的到货单——没填实收的单子不代表"没到货"。
     */
    @Select("""
            SELECT LEAST(COALESCE(k.plan_qty, 0), COALESCE((
                       SELECT SUM(ii.actual_qty) FROM inbound_item ii
                       JOIN inbound_order io ON io.id = ii.inbound_id
                       JOIN purchase_order po ON po.id = io.po_id
                       WHERE po.sales_date = #{salesDate} AND ii.sku_id = #{skuId}
                         AND io.status = 'DONE'
                   ), 0)) - COALESCE(k.reserved_qty, 0)
            FROM stock_sku k
            WHERE k.sales_date = #{salesDate} AND k.sku_id = #{skuId}
            """)
    Integer selectOnHand(@Param("salesDate") LocalDate salesDate, @Param("skuId") Long skuId);

    /**
     * 预占：reserved_qty += qty，并且不允许超过 plan_qty。
     * 返回 0 表示库存行不存在或已被占满。
     */
    @Update("""
            UPDATE stock_sku
            SET reserved_qty = reserved_qty + #{qty}
            WHERE sales_date = #{salesDate} AND sku_id = #{skuId}
              AND reserved_qty + #{qty} <= plan_qty
            """)
    int incrReserved(@Param("salesDate") LocalDate salesDate,
                     @Param("skuId") Long skuId,
                     @Param("qty") int qty);

    /** 释放：reserved_qty -= qty，不允许减成负数 */
    @Update("""
            UPDATE stock_sku
            SET reserved_qty = reserved_qty - #{qty}
            WHERE sales_date = #{salesDate} AND sku_id = #{skuId}
              AND reserved_qty >= #{qty}
            """)
    int decrReserved(@Param("salesDate") LocalDate salesDate,
                     @Param("skuId") Long skuId,
                     @Param("qty") int qty);
}
