package com.freshmart.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * AI 可调用的工具（Function Calling）。
 * <p>关键：所有查询都从 ToolContext 里取 userId，绝不信任模型传入的用户标识，
 * 否则用户能通过"帮我查订单 XXX"越权看到别人的订单。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiTools {

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;

    @Tool(description = "按订单号查询订单状态、金额、履约日和商品明细。只在用户主动提供了订单号时使用")
    public String queryOrder(@ToolParam(description = "订单号，形如 FM202611081234567890") String orderNo,
                             ToolContext context) {
        ToolCallRecorder.record("queryOrder");
        Long userId = currentUserId(context);
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo));
        if (order == null) {
            return "没有找到订单 " + orderNo + "，请确认订单号是否正确。";
        }
        if (!order.getUserId().equals(userId)) {
            // 不暴露"订单存在但不属于你"，统一按不存在处理
            return "没有找到订单 " + orderNo + "，请确认订单号是否正确。";
        }
        List<SaleOrderItemPO> items = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getOrderId, order.getId()));
        StringBuilder sb = new StringBuilder();
        sb.append("订单 ").append(order.getOrderNo())
                .append("，状态：").append(statusCn(order.getStatus()))
                .append("，履约日：").append(order.getSalesDate())
                .append("，实付：").append(money(order.getPayAmountCent()));
        if (order.getRefundAmountCent() != null && order.getRefundAmountCent() > 0) {
            sb.append("，已退：").append(money(order.getRefundAmountCent()));
        }
        sb.append("。商品：");
        for (SaleOrderItemPO i : items) {
            sb.append(i.getSkuName()).append(" x").append(i.getQuantity());
            if ("SHORTAGE".equals(i.getStatus())) {
                sb.append("（缺货）");
            }
            if (i.getRefundCent() != null && i.getRefundCent() > 0) {
                sb.append("（退").append(i.getRefundCent()).append("分）");
            }
            sb.append("；");
        }
        return sb.toString();
    }

    @Tool(description = """
            查询当前登录用户最近的 5 笔订单（订单号、状态、金额、履约日）。
            只要用户问到自己订单的任何问题（"我的订单""到哪了""什么时候能取""发货了吗"），
            都必须先调用本工具，**不要反问用户订单号**——订单号可以从这里查出来。""")
    public String myRecentOrders(ToolContext context) {
        ToolCallRecorder.record("myRecentOrders");
        Long userId = currentUserId(context);
        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getUserId, userId)
                .orderByDesc(SaleOrderPO::getId)
                .last("limit 5"));
        if (orders.isEmpty()) {
            return "该用户还没有订单。";
        }
        StringBuilder sb = new StringBuilder("最近订单：\n");
        for (SaleOrderPO o : orders) {
            sb.append("- ").append(o.getOrderNo())
                    .append(" ").append(statusCn(o.getStatus()))
                    .append(" ").append(money(o.getPayAmountCent()))
                    .append(" 履约日").append(o.getSalesDate()).append("\n");
        }
        return sb.toString();
    }

    private Long currentUserId(ToolContext context) {
        Object v = context.getContext().get("userId");
        return v instanceof Long l ? l : Long.valueOf(String.valueOf(v));
    }

    /**
     * 金额统一给「元」并保留两位小数，同时带「分」原值。
     * <p>为什么不让模型自己换算：实测它会把 4179 分说成"89.5 元"——大模型做算术不可靠，
     * 工具返回值必须是能直接抄的最终口径。
     */
    private String money(Long cent) {
        long c = cent == null ? 0L : cent;
        return String.format("%.2f 元（%d 分）", c / 100.0, c);
    }

    private String statusCn(String status) {
        return switch (status) {
            case "PENDING_PAY" -> "待支付";
            case "PAID" -> "已支付（待分拣）";
            case "SORTING" -> "分拣中";
            case "SORTED" -> "已分拣（待配送）";
            case "DELIVERING" -> "配送中";
            case "ARRIVED" -> "已到达自提点，可自提";
            case "COMPLETED" -> "已完成";
            case "CANCELLED" -> "已取消";
            case "REFUNDING" -> "退款中";
            case "PARTIAL_COMPLETED" -> "部分完成";
            default -> status;
        };
    }
}
