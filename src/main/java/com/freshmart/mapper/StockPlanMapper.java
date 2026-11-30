package com.freshmart.mapper;

import com.freshmart.domain.vo.SkuQtyVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDate;
import java.util.List;

/**
 * 排产与补采用到的聚合查询。
 * <p>为什么单独建一个 Mapper：这些是"跨表按 SKU 汇总"，塞进任何一个业务 Mapper 都不合适；
 * 而且 SQL 写在这里，面试时可以直接指着讲"需求/已采购/上期销量"三个口径的区别。
 */
@Mapper
public interface StockPlanMapper {

    /** 该履约日的需求量：已支付且没取消的订单（待支付的还没算数） */
    @Select("""
            SELECT i.sku_id AS skuId, SUM(i.quantity) AS qty
            FROM sale_order_item i
            JOIN sale_order o ON o.id = i.order_id
            WHERE o.sales_date = #{salesDate}
              AND o.status NOT IN ('CANCELLED', 'PENDING_PAY')
            GROUP BY i.sku_id
            """)
    List<SkuQtyVO> sumDemand(@Param("salesDate") LocalDate salesDate);

    /** 该履约日已经下过的采购量（含补采的各轮，关单的不算） */
    @Select("""
            SELECT pi.sku_id AS skuId, SUM(pi.plan_qty) AS qty
            FROM purchase_order_item pi
            JOIN purchase_order po ON po.id = pi.po_id
            WHERE po.sales_date = #{salesDate}
              AND po.status <> 'CLOSED'
            GROUP BY pi.sku_id
            """)
    List<SkuQtyVO> sumPurchased(@Param("salesDate") LocalDate salesDate);

    /** 上期实际卖出去的量：只统计真正履约完成的订单，作为排产参考值 */
    @Select("""
            SELECT i.sku_id AS skuId, SUM(i.quantity) AS qty
            FROM sale_order_item i
            JOIN sale_order o ON o.id = i.order_id
            WHERE o.sales_date = #{salesDate}
              AND o.status IN ('COMPLETED', 'PARTIAL_COMPLETED')
            GROUP BY i.sku_id
            """)
    List<SkuQtyVO> sumCompleted(@Param("salesDate") LocalDate salesDate);

    /**
     * 还需要交付的量：只统计 {@code NORMAL} 的订单行。
     * <p>和 {@link #sumDemand} 的区别：缺货行已经退款、替换行已经换了别的 SKU，
     * 这两种都不该再算进"这个 SKU 还要买多少"，否则补采会越补越多。
     */
    @Select("""
            SELECT i.sku_id AS skuId, SUM(i.quantity) AS qty
            FROM sale_order_item i
            JOIN sale_order o ON o.id = i.order_id
            WHERE o.sales_date = #{salesDate}
              AND o.status NOT IN ('CANCELLED', 'PENDING_PAY')
              AND i.status = 'NORMAL'
            GROUP BY i.sku_id
            """)
    List<SkuQtyVO> sumDemandToDeliver(@Param("salesDate") LocalDate salesDate);

    /**
     * 该履约日的累计实收：把所有**已提交**的到货单的实收按 SKU 加总。
     *
     * <p>两个关键点，少一个就会出错：
     * <ol>
     *   <li><b>要累计</b>：补采之后同一个 SKU 可能分几张采购单到货，只算当前这张单的话，
     *       第二批货到的时候第一批已经满足的订单会被重新算成缺货</li>
     *   <li><b>只算 DONE 的到货单</b>：运营点了「创建到货单」但还没填实收时，
     *       这张单的 actual_qty 全是 0；如果把它算进累计，就等于告诉分配器
     *       "这个 SKU 一件没到"，整批订单会被误判缺货并退款。</li>
     * </ol>
     */
    @Select("""
            SELECT it.sku_id AS skuId, SUM(it.actual_qty) AS qty
            FROM inbound_item it
            JOIN inbound_order io ON io.id = it.inbound_id
            JOIN purchase_order po ON po.id = io.po_id
            WHERE po.sales_date = #{salesDate}
              AND io.status = 'DONE'
            GROUP BY it.sku_id
            """)
    List<SkuQtyVO> sumReceived(@Param("salesDate") LocalDate salesDate);
}
