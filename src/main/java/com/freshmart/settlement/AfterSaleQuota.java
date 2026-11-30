package com.freshmart.settlement;

/**
 * 售后可退额度——纯函数，好测。
 *
 * <p>为什么要单独抽出来：早期只减"已经退成功的钱"（refund_record），
 * 于是**两张售后单可以同时读到同一份额度**：
 * <pre>
 *   实付 798，用户先申请 500（还没审核 → 没有退款单），再申请 500（也通过）
 *   运营逐个通过 → 退出去 1000，比实付还多
 * </pre>
 * 正确口径要减两部分：**已退的**（退款单 INIT/PROCESSING/SUCCESS，含在途）
 * 加上**已申请未驳回的**（售后单 INIT/PROCESSING）。
 *
 * <p>公式：{@code 可退 = max(实付 − 已退 − 在审, 0)}
 */
public final class AfterSaleQuota {

    private AfterSaleQuota() {
    }

    /**
     * @param payAmountCent    订单实付（分）
     * @param refundedCent     已产生退款单的金额（含 INIT/PROCESSING，钱已经承诺出去了）
     * @param pendingClaimCent 已提交但还没审核完的售后申请金额
     * @return 还能申请/审核通过的额度，永不为负
     */
    public static long available(long payAmountCent, long refundedCent, long pendingClaimCent) {
        long left = payAmountCent - Math.max(refundedCent, 0L) - Math.max(pendingClaimCent, 0L);
        return Math.max(left, 0L);
    }

    /** 申请金额是否在额度内（0 元或负数直接拒绝） */
    public static boolean allow(long payAmountCent, long refundedCent, long pendingClaimCent,
                                long requestCent) {
        if (requestCent <= 0) {
            return false;
        }
        return requestCent <= available(payAmountCent, refundedCent, pendingClaimCent);
    }

    /**
     * 审核阶段的口径：此时这张单自己已经从"在审"转成"通过"，
     * 所以只比对「已退回的 + 本单金额」是否超过实付。
     */
    public static boolean allowOnAudit(long payAmountCent, long refundedCent, long thisCent) {
        if (thisCent <= 0) {
            return false;
        }
        return refundedCent + thisCent <= payAmountCent;
    }
}
