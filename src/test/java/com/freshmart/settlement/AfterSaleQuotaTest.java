package com.freshmart.settlement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 售后额度：防的是"两张待审核的售后单各自通过，加起来超过实付"。
 *
 * <p>实付 798 的例子：
 * <pre>
 *   先申请 500（还没审核，没有退款单）→ 只减"已退"的话，第二次申请 500 也会通过
 *   运营逐个通过 → 退出去 1000，比实付还多 202
 * </pre>
 */
class AfterSaleQuotaTest {

    private static final long PAY = 798L;

    @Test
    @DisplayName("什么都没退 → 额度就是实付")
    void nothingRefunded() {
        assertThat(AfterSaleQuota.available(PAY, 0, 0)).isEqualTo(PAY);
    }

    @Test
    @DisplayName("已退 300 → 只剩 498")
    void refundedDeducted() {
        assertThat(AfterSaleQuota.available(PAY, 300, 0)).isEqualTo(498);
    }

    @Test
    @DisplayName("已退 300 + 在审 200 → 只剩 298（在审也要扣，这是关键）")
    void pendingClaimDeducted() {
        assertThat(AfterSaleQuota.available(PAY, 300, 200)).isEqualTo(298);
    }

    @Test
    @DisplayName("已退满 → 额度 0")
    void fullyRefunded() {
        assertThat(AfterSaleQuota.available(PAY, PAY, 0)).isZero();
    }

    @Test
    @DisplayName("数据异常（退款比实付还多）→ 额度按 0 算，不能是负数")
    void neverNegative() {
        assertThat(AfterSaleQuota.available(PAY, PAY + 500, 0)).isZero();
    }

    @Test
    @DisplayName("申请额度：等于剩余可以，多 1 分就不行")
    void allowBoundary() {
        assertThat(AfterSaleQuota.allow(PAY, 300, 200, 298)).isTrue();
        assertThat(AfterSaleQuota.allow(PAY, 300, 200, 299)).isFalse();
    }

    @Test
    @DisplayName("申请 0 元或负数 → 直接拒绝")
    void rejectNonPositive() {
        assertThat(AfterSaleQuota.allow(PAY, 0, 0, 0)).isFalse();
        assertThat(AfterSaleQuota.allow(PAY, 0, 0, -5)).isFalse();
    }

    @Test
    @DisplayName("审核口径：已退 + 本单 ≤ 实付 才通过")
    void auditBoundary() {
        assertThat(AfterSaleQuota.allowOnAudit(PAY, 500, 298)).isTrue();
        assertThat(AfterSaleQuota.allowOnAudit(PAY, 500, 299)).isFalse();
        assertThat(AfterSaleQuota.allowOnAudit(PAY, 0, PAY)).isTrue();
    }
}
