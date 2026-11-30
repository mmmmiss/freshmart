package com.freshmart.trade;

import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;

import java.util.Map;
import java.util.Set;

/**
 * 订单状态机：只允许白名单内的流转，其余一律抛异常。
 * <p>为什么不用枚举 + if：状态一多，散落在 service 里的 if 会互相矛盾，
 * 集中成一张表，改规则只改一处，也方便画图给面试官看。
 */
public final class OrderStatus {

    public static final String PENDING_PAY = "PENDING_PAY";
    public static final String PAID = "PAID";
    public static final String SORTING = "SORTING";
    public static final String SORTED = "SORTED";
    public static final String DELIVERING = "DELIVERING";
    public static final String ARRIVED = "ARRIVED";
    public static final String COMPLETED = "COMPLETED";
    public static final String PARTIAL_COMPLETED = "PARTIAL_COMPLETED";
    public static final String CANCELLED = "CANCELLED";
    public static final String REFUNDING = "REFUNDING";

    private static final Map<String, Set<String>> ALLOWED = Map.ofEntries(
            Map.entry(PENDING_PAY, Set.of(PAID, CANCELLED)),
            Map.entry(PAID, Set.of(SORTING, REFUNDING, CANCELLED)),
            Map.entry(SORTING, Set.of(SORTED, PARTIAL_COMPLETED)),
            Map.entry(SORTED, Set.of(DELIVERING)),
            Map.entry(DELIVERING, Set.of(ARRIVED, PARTIAL_COMPLETED)),
            Map.entry(ARRIVED, Set.of(COMPLETED, PARTIAL_COMPLETED)),
            Map.entry(REFUNDING, Set.of(CANCELLED, PAID)),
            Map.entry(COMPLETED, Set.of()),
            Map.entry(PARTIAL_COMPLETED, Set.of()),
            Map.entry(CANCELLED, Set.of())
    );

    private OrderStatus() {
    }

    public static boolean canTransit(String from, String to) {
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static void assertTransit(String from, String to) {
        if (!canTransit(from, to)) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL,
                    "订单状态不允许从 " + from + " 变为 " + to);
        }
    }

    /** 状态中文名：运营台、客服话术、日志共用一份，避免各处各写一版 */
    public static String chinese(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case PENDING_PAY -> "待支付";
            case PAID -> "已支付";
            case SORTING -> "分拣中";
            case SORTED -> "已分拣";
            case DELIVERING -> "配送中";
            case ARRIVED -> "已到自提点";
            case COMPLETED -> "已完成";
            case PARTIAL_COMPLETED -> "部分完成";
            case CANCELLED -> "已取消";
            case REFUNDING -> "退款中";
            default -> status;
        };
    }
}
