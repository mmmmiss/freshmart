package com.freshmart.settlement;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 售后幂等键：防连点的第一道闸。
 *
 * <p>两个要求：
 * <ul>
 *   <li>同一份申请必须算出同一个键——否则连点两次照样生成两张售后单</li>
 *   <li>内容有任何实质变化必须换键——否则用户改个金额、改个理由就被当成重复提交</li>
 * </ul>
 */
class AfterSaleIdemKeyTest {

    private static final Long USER = 3L;
    private static final String ORDER = "FM202611120001";

    @Test
    @DisplayName("同一份申请 → 同一个键（连点两次会被拦住）")
    void sameContentSameKey() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");

        assertThat(a).isEqualTo(b);
    }

    @Test
    @DisplayName("原因首尾空格不影响键（用户手滑多打一个空格不该变成新申请）")
    void reasonIsTrimmed() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "  草莓压坏了 ");

        assertThat(a).isEqualTo(b);
    }

    @Test
    @DisplayName("金额变了 → 必须换键（改金额是另一次申请）")
    void amountChangeDetected() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 800L, "草莓压坏了");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("售后类型变了 → 必须换键")
    void typeChangeDetected() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, null, ORDER, "REFUND", 1200L, "草莓压坏了");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("订单变了 → 必须换键，不能把 A 单的售后单返给 B 单")
    void orderChangeDetected() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, null, "FM202611120002", "QUALITY", 1200L, "草莓压坏了");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("用户变了 → 必须换键")
    void userChangeDetected() {
        String a = AfterSaleIdemKey.of(USER, null, ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(9L, null, ORDER, "QUALITY", 1200L, "草莓压坏了");

        assertThat(a).isNotEqualTo(b);
    }

    @Test
    @DisplayName("前端给了 requestId → 以它为准：内容改了一点也算同一次提交（重试语义）")
    void requestIdWins() {
        String a = AfterSaleIdemKey.of(USER, "as-1-abc", ORDER, "QUALITY", 1200L, "草莓压坏了");
        String b = AfterSaleIdemKey.of(USER, "as-1-abc", ORDER, "QUALITY", 900L, "换个说法");

        assertThat(a).isEqualTo(b);
        assertThat(a).startsWith("rid:");
    }

    @Test
    @DisplayName("不传 requestId 时用业务键，带 biz: 前缀；长度不超过列宽 64")
    void bizKeyShape() {
        String k = AfterSaleIdemKey.of(USER, "  ", ORDER, "QUALITY", 1200L, "草莓压坏了");

        assertThat(k).startsWith("biz:");
        assertThat(k.length()).isLessThanOrEqualTo(64);
    }
}
