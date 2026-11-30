package com.freshmart.domain.calc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 对账公式：差额 =（实收 - 应退）- 应收，且只有商品类退款冲减应收。
 * <p>这里用的是真实跑通过的一次数据量级：订单 100 元、缺货退 20 元。
 */
class SettlementCalculatorTest {

    @Test
    @DisplayName("正常订单：实收 = 应收 → 差额 0")
    void normalOrder() {
        long receivable = SettlementCalculator.receivable(false, 10000, 0);
        long diff = SettlementCalculator.diff(10000, 0, receivable);

        assertThat(receivable).isEqualTo(10000);
        assertThat(diff).isZero();
        assertThat(SettlementCalculator.status(diff)).isEqualTo("MATCHED");
    }

    @Test
    @DisplayName("缺货退款 20 元：应收被冲减，账仍然平")
    void shortageRefund() {
        long receivable = SettlementCalculator.receivable(false, 10000, 2000);
        long diff = SettlementCalculator.diff(10000, 2000, receivable);

        assertThat(receivable).isEqualTo(8000);
        assertThat(diff).isZero();
        assertThat(SettlementCalculator.status(diff)).isEqualTo("MATCHED");
    }

    @Test
    @DisplayName("迟到支付：订单已取消（应收 0），钱到账后全额退回 → 差额 0")
    void latePayRefunded() {
        long receivable = SettlementCalculator.receivable(true, 10000, 0);
        long diff = SettlementCalculator.diff(10000, 10000, receivable);

        assertThat(receivable).isZero();
        assertThat(diff).isZero();
    }

    @Test
    @DisplayName("重复支付：多收的一笔退回去（资金类，不冲减应收）")
    void duplicatePayRefunded() {
        long receivable = SettlementCalculator.receivable(false, 10000, 0);
        long diff = SettlementCalculator.diff(20000, 10000, receivable);

        assertThat(diff).isZero();
    }

    @Test
    @DisplayName("商品类退款超过应付 → 应收兜底为 0，不会变成负数")
    void goodsRefundExceedsPay() {
        long receivable = SettlementCalculator.receivable(false, 10000, 12000);

        assertThat(receivable).isZero();
    }

    @Test
    @DisplayName("取消但没付过钱 → 应收 0、差额 0")
    void cancelledAndUnpaid() {
        assertThat(SettlementCalculator.receivable(true, 10000, 0)).isZero();
        assertThat(SettlementCalculator.diff(0, 0, 0)).isZero();
    }

    @Test
    @DisplayName("账不平时能识别出来")
    void mismatchDetected() {
        long diff = SettlementCalculator.diff(10000, 0, 9800);

        assertThat(diff).isEqualTo(200);
        assertThat(SettlementCalculator.status(diff)).isEqualTo("DIFF");
    }

    @Test
    @DisplayName("对账范围：待支付、超时关单的订单不参与对账（否则差额永远不平）")
    void settlementScope() {
        // 已支付 → 参与
        assertThat(SettlementCalculator.inScope(false, 2490)).isTrue();
        // 待支付（钱没进来）→ 不参与
        assertThat(SettlementCalculator.inScope(false, 0)).isFalse();
        // 超时关单（从没付过）→ 不参与
        assertThat(SettlementCalculator.inScope(false, 0)).isFalse();
        // 已取消但付过款（迟到支付/全缺货退款）→ 要参与，否则退款单没处对
        assertThat(SettlementCalculator.inScope(true, 1299)).isTrue();
        // 已取消且从没付过 → 参与也无害（各项都是 0），保留可追溯
        assertThat(SettlementCalculator.inScope(true, 0)).isTrue();
    }

    @Test
    @DisplayName("退款分类：只有商品类冲减应收")
    void refundTypeClassification() {
        assertThat(SettlementCalculator.isGoodsRefund("SHORTAGE")).isTrue();
        assertThat(SettlementCalculator.isGoodsRefund("WEIGH")).isTrue();
        assertThat(SettlementCalculator.isGoodsRefund("AFTER_SALE")).isTrue();
        // 替换差价也是"货变了钱跟着变"，必须冲减应收，否则差额对不平
        assertThat(SettlementCalculator.isGoodsRefund("SUBSTITUTE")).isTrue();

        assertThat(SettlementCalculator.isGoodsRefund("LATE_PAY")).isFalse();
        assertThat(SettlementCalculator.isGoodsRefund("DUPLICATE_PAY")).isFalse();
        assertThat(SettlementCalculator.isGoodsRefund(null)).isFalse();
    }
}
