package com.freshmart.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;

/**
 * 按履约日清空测试数据（只给演示/联调用）。
 *
 * <p>为什么需要：分配是「按履约日全量、按支付时间先到先得」的，同一天里前面下的测试单
 * 一定会参与分配，想干净地跑一遍"下单 → 截单 → 到货 → 替换 → 对账"，就得能把这天清空。
 *
 * <p>删除顺序必须从子表往父表删，否则外键/残留数据会挡着。
 * 真实生产系统不会提供这个接口，这里只是为了能反复演示。
 */
@Mapper
public interface DayResetMapper {

    @Delete("""
            DELETE w FROM weigh_record w
            JOIN sorting_task t ON t.id = w.task_id
            JOIN pickup_batch b ON b.id = t.batch_id
            WHERE b.sales_date = #{d}
            """)
    int weighRecords(@Param("d") LocalDate d);

    @Delete("""
            DELETE si FROM settlement_item si
            JOIN settlement s ON s.id = si.settlement_id
            WHERE s.sales_date = #{d}
            """)
    int settlementItems(@Param("d") LocalDate d);

    @Delete("DELETE FROM settlement WHERE sales_date = #{d}")
    int settlements(@Param("d") LocalDate d);

    @Delete("""
            DELETE r FROM refund_record r
            JOIN sale_order o ON o.id = r.order_id
            WHERE o.sales_date = #{d}
            """)
    int refunds(@Param("d") LocalDate d);

    @Delete("""
            DELETE p FROM payment p
            JOIN sale_order o ON o.id = p.order_id
            WHERE o.sales_date = #{d}
            """)
    int payments(@Param("d") LocalDate d);

    @Delete("""
            DELETE l FROM order_status_log l
            JOIN sale_order o ON o.id = l.order_id
            WHERE o.sales_date = #{d}
            """)
    int orderLogs(@Param("d") LocalDate d);

    @Delete("""
            DELETE a FROM after_sale_order a
            JOIN sale_order o ON o.id = a.order_id
            WHERE o.sales_date = #{d}
            """)
    int afterSales(@Param("d") LocalDate d);

    @Delete("""
            DELETE t FROM sorting_task t
            JOIN pickup_batch b ON b.id = t.batch_id
            WHERE b.sales_date = #{d}
            """)
    int sortingTasks(@Param("d") LocalDate d);

    @Delete("""
            DELETE ii FROM inbound_item ii
            JOIN inbound_order io ON io.id = ii.inbound_id
            JOIN purchase_order po ON po.id = io.po_id
            WHERE po.sales_date = #{d}
            """)
    int inboundItems(@Param("d") LocalDate d);

    @Delete("""
            DELETE io FROM inbound_order io
            JOIN purchase_order po ON po.id = io.po_id
            WHERE po.sales_date = #{d}
            """)
    int inboundOrders(@Param("d") LocalDate d);

    @Delete("""
            DELETE pi FROM purchase_order_item pi
            JOIN purchase_order po ON po.id = pi.po_id
            WHERE po.sales_date = #{d}
            """)
    int purchaseItems(@Param("d") LocalDate d);

    @Delete("DELETE FROM purchase_order WHERE sales_date = #{d}")
    int purchaseOrders(@Param("d") LocalDate d);

    @Delete("""
            DELETE l FROM delivery_status_log l
            JOIN delivery_order d ON d.id = l.delivery_id
            JOIN pickup_batch b ON b.id = d.batch_id
            WHERE b.sales_date = #{d}
            """)
    int deliveryLogs(@Param("d") LocalDate d);

    @Delete("""
            DELETE d FROM delivery_order d
            JOIN pickup_batch b ON b.id = d.batch_id
            WHERE b.sales_date = #{d}
            """)
    int deliveries(@Param("d") LocalDate d);

    @Delete("""
            DELETE bi FROM batch_item bi
            JOIN pickup_batch b ON b.id = bi.batch_id
            WHERE b.sales_date = #{d}
            """)
    int batchItems(@Param("d") LocalDate d);

    @Delete("DELETE FROM pickup_batch WHERE sales_date = #{d}")
    int batches(@Param("d") LocalDate d);

    @Delete("""
            DELETE i FROM sale_order_item i
            JOIN sale_order o ON o.id = i.order_id
            WHERE o.sales_date = #{d}
            """)
    int orderItems(@Param("d") LocalDate d);

    @Delete("DELETE FROM sale_order WHERE sales_date = #{d}")
    int orders(@Param("d") LocalDate d);

    @Delete("DELETE FROM stock_reserve_log WHERE sales_date = #{d}")
    int reserveLogs(@Param("d") LocalDate d);

    /** 库存行保留（计划量是运营排的），只把占用/实收/分拣/销售数清回 0 */
    @Update("""
            UPDATE stock_sku
            SET reserved_qty = 0, inbound_qty = 0, sorted_qty = 0, sold_qty = 0
            WHERE sales_date = #{d}
            """)
    int resetStock(@Param("d") LocalDate d);
}
