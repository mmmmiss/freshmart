package com.freshmart.settlement;

import com.freshmart.trade.RequestDigest;

/**
 * 售后申请的幂等键——纯函数，好测。
 *
 * <p>为什么售后需要幂等键：下单有 {@code requestId}，售后却没有。
 * 用户手抖点两下「申请售后」，就会生成两条售后单、运营看到两张一样的投诉。
 * 钱不会多退（审核按状态位 + 可退额度兜底），但单子重复本身就是脏数据。
 *
 * <p>键的取法（优先级从高到低）：
 * <ol>
 *   <li>前端给了 {@code requestId} → 用它（同一个键 = 同一次提交动作）</li>
 *   <li>没给 → 用「用户 + 订单 + 类型 + 金额 + 原因」算摘要。
 *       这样服务端自己就能防连点，不依赖前端改造；
 *       同一单同一理由同一金额重复提交，本来就是同一件事。</li>
 * </ol>
 *
 * <p>前缀 {@code rid:} / {@code biz:} 是为了在库里一眼看出这个键是谁给的。
 */
public final class AfterSaleIdemKey {

    private static final int LEN = 32;

    private AfterSaleIdemKey() {
    }

    public static String of(Long userId, String requestId, String orderNo, String type,
                            Long amountCent, String reason) {
        if (requestId != null && !requestId.isBlank()) {
            return "rid:" + RequestDigest.sha256Hex(requestId.trim()).substring(0, LEN);
        }
        String raw = "u:" + userId
                + "|o:" + (orderNo == null ? "" : orderNo.trim())
                + "|t:" + (type == null ? "" : type.trim())
                + "|a:" + (amountCent == null ? 0L : amountCent)
                + "|r:" + (reason == null ? "" : reason.trim());
        return "biz:" + RequestDigest.sha256Hex(raw).substring(0, LEN);
    }
}
