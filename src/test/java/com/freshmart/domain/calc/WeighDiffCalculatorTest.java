package com.freshmart.domain.calc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 称重差异规则边界测试。
 * <p>基准数据取真实种子 SKU：小油菜 500g / 399 分。
 */
class WeighDiffCalculatorTest {

    private static final int EST = 500;
    private static final long AMOUNT = 399L;

    @Test
    @DisplayName("称得和标称一样 → 不处理")
    void exactWeight() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 500, AMOUNT);

        assertThat(r.diffG()).isZero();
        assertThat(r.diffRateBp()).isZero();
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.NONE);
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("少 2%（-200bp）→ 在 ±5% 内，不处理")
    void slightlyUnder() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 490, AMOUNT);

        assertThat(r.diffG()).isEqualTo(-10);
        assertThat(r.diffRateBp()).isEqualTo(-200);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.NONE);
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("刚好 -5%（-500bp）→ 边界内，不处理")
    void exactlyFivePercentUnder() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 475, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(-500);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.NONE);
    }

    @Test
    @DisplayName("少 10%（-1000bp）→ 按比例退款 40 分")
    void tenPercentUnder() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 450, AMOUNT);

        assertThat(r.diffG()).isEqualTo(-50);
        assertThat(r.diffRateBp()).isEqualTo(-1000);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.REFUND);
        // 399 × 50 / 500 = 39.9 → 四舍五入 40
        assertThat(r.refundCent()).isEqualTo(40L);
        assertThat(r.message()).contains("-10.0%").contains("40");
    }

    @Test
    @DisplayName("刚好 +5%（+500bp）→ 边界内，不处理")
    void exactlyFivePercentOver() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 525, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(500);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.NONE);
    }

    @Test
    @DisplayName("超重 +12% → 不补款")
    void overWeightRefundsNothing() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 560, AMOUNT);

        assertThat(r.diffG()).isEqualTo(60);
        assertThat(r.diffRateBp()).isEqualTo(1200);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.OVER);
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("刚好 +20%（+2000bp）→ 仍自动处理，不补款")
    void justAtOverLimit() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 600, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(2000);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.OVER);
    }

    @Test
    @DisplayName("超出 +20% → 转人工")
    void overLimitGoesManual() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 601, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(2020);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.MANUAL);
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("少 35.1% → 转人工，不自动退")
    void wayTooLightGoesManual() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 324, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(-3520);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.MANUAL);
        assertThat(r.refundCent()).isZero();
    }

    @Test
    @DisplayName("刚好 -30%（-3000bp）→ 仍自动退款，不超过人工线")
    void justAtUnderLimit() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, 350, AMOUNT);

        assertThat(r.diffRateBp()).isEqualTo(-3000);
        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.REFUND);
        // 399 × 150 / 500 = 119.7 → 120
        assertThat(r.refundCent()).isEqualTo(120L);
    }

    @Test
    @DisplayName("标称重量没维护（0g）→ 转人工，不能静默放过")
    void zeroEstimatedWeight() {
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(0, 500, AMOUNT);

        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.MANUAL);
        assertThat(r.refundCent()).isZero();
        assertThat(r.message()).contains("标称重量");
    }

    @Test
    @DisplayName("退款金额按半分进位（对用户有利）")
    void refundRoundsHalfUp() {
        // 5 分 × 100g / 1000g = 0.5 分 → 进到 1 分
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(1000, 900, 5L);

        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.REFUND);
        assertThat(r.refundCent()).isEqualTo(1L);
    }

    @Test
    @DisplayName("订单行金额太小时退款可能为 0，此时不该生成退款单")
    void tinyAmountYieldsNoRefund() {
        // 1 分 × 100g / 1000g = 0.1 分 → 0
        WeighDiffCalculator.Result r = WeighDiffCalculator.calc(1000, 900, 1L);

        assertThat(r.action()).isEqualTo(WeighDiffCalculator.Action.REFUND);
        assertThat(r.refundCent()).isZero();
        assertThat(r.refundable()).isFalse();
    }

    @Test
    @DisplayName("退款金额永远不超过订单行金额")
    void refundNeverExceedsLineAmount() {
        for (int actual = 351; actual <= 449; actual += 7) {
            WeighDiffCalculator.Result r = WeighDiffCalculator.calc(EST, actual, AMOUNT);
            assertThat(r.refundCent()).isLessThanOrEqualTo(AMOUNT);
        }
    }

    @Test
    @DisplayName("万分比格式化")
    void formatBasisPoints() {
        assertThat(WeighDiffCalculator.fmt(-1000)).isEqualTo("-10.0%");
        assertThat(WeighDiffCalculator.fmt(520)).isEqualTo("5.2%");
    }
}
