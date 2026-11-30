package com.freshmart.domain.calc;

import java.util.Set;

/**
 * 对账计算——纯函数，不碰数据库。
 *
 * <pre>
 * 应收（净应收） = 订单应付 - 商品类退款（缺货 / 称重 / 售后）
 * 差额           = (实收 - 应退) - 应收
 * </pre>
 *
 * <p>为什么退款要分两类：
 * <ul>
 *   <li><b>商品类</b>（缺货/称重/售后）：货少给了，用户本来就不该付这部分 → 冲减应收</li>
 *   <li><b>资金类</b>（重复支付/迟到支付）：货没问题，多收的钱退回去 → 不冲减应收</li>
 * </ul>
 * 两类混在一起算，差额就永远对不平（早期版本正是这么错的，见 README 踩坑记录）。
 */
public final class SettlementCalculator {

    /**
     * 商品类退款：冲减应收。
     * <p>SUBSTITUTE（替换差价）必须算进来：用户付的是原商品的价，拿到的是便宜些的替代品，
     * 差价退回去以后"他本来该付多少"就变了；漏掉它会让对账差额永久差这一笔。
     */
    public static final Set<String> GOODS_REFUND_TYPES =
            Set.of("SHORTAGE", "WEIGH", "AFTER_SALE", "SUBSTITUTE");

    public static final String STATUS_MATCHED = "MATCHED";
    public static final String STATUS_DIFF = "DIFF";

    private SettlementCalculator() {
    }

    public static boolean isGoodsRefund(String sourceType) {
        return sourceType != null && GOODS_REFUND_TYPES.contains(sourceType);
    }

    /**
     * 对账范围：只有产生过资金流的订单才参与对账。
     * <p>待支付 / 超时关单的订单钱还没进来，算进应收会产生假差异；
     * 已取消的订单要保留（它可能已经付过款、并且退过款）。
     */
    public static boolean inScope(boolean cancelled, long paidCent) {
        return paidCent > 0 || cancelled;
    }

    /**
     * 净应收：取消的订单一件货都没交付，应收为 0；否则应付减商品类退款，且不低于 0。
     */
    public static long receivable(boolean cancelled, long payAmountCent, long goodsRefundCent) {
        if (cancelled) {
            return 0L;
        }
        return Math.max(payAmountCent - goodsRefundCent, 0L);
    }

    /**
     * 差额 = (实收 - 应退) - 应收。等于 0 才叫账平。
     */
    public static long diff(long paidCent, long refundCent, long receivableCent) {
        return (paidCent - refundCent) - receivableCent;
    }

    public static String status(long diffCent) {
        return diffCent == 0L ? STATUS_MATCHED : STATUS_DIFF;
    }
}
