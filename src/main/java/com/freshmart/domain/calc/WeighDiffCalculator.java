package com.freshmart.domain.calc;

/**
 * 称重差异计算——纯函数，不碰数据库、不碰 Spring，方便单测（{@code WeighDiffCalculatorTest}）。
 *
 * <p>规则（docs/01 §8）：
 * <ul>
 *   <li>|差异率| ≤ 5%          不处理（称重损耗在合理范围）</li>
 *   <li>差异率 &lt; -5%（少称）  按「少掉的重量 / 标称重量」比例退款</li>
 *   <li>差异率 &gt; +5%（超重）  不补款，商家承担</li>
 *   <li>&gt; +20% 或 &lt; -30%   差异过大，转人工复核</li>
 * </ul>
 *
 * <p>金额一律用「分」，重量一律用「克」，差异率用万分比（bp），全程整型，避免浮点误差。
 */
public final class WeighDiffCalculator {

    /** ±5%：这个范围内不处理 */
    public static final int NORMAL_BP = 500;
    /** +20%：超过就转人工 */
    public static final int OVER_LIMIT_BP = 2000;
    /** -30%：低于就转人工 */
    public static final int UNDER_LIMIT_BP = -3000;

    /** 处理方式 */
    public enum Action {
        /** 差异在合理范围内，不动 */
        NONE,
        /** 少称，按比例退款 */
        REFUND,
        /** 超重，不补款 */
        OVER,
        /** 差异超限，转人工 */
        MANUAL
    }

    /**
     * @param estWeightG    标称重量（克）
     * @param actualWeightG 实际称重（克）
     * @param diffG         实际 - 标称
     * @param diffRateBp    差异率，万分比（-1000 = -10%）
     * @param action        处理方式
     * @param refundCent    应退金额（分），只有 REFUND 时大于 0
     * @param message       给运营看的中文说明
     */
    public record Result(int estWeightG, int actualWeightG, int diffG, int diffRateBp,
                         Action action, long refundCent, String message) {

        public boolean refundable() {
            return refundCent > 0;
        }
    }

    private WeighDiffCalculator() {
    }

    public static Result calc(int estWeightG, int actualWeightG, long itemAmountCent) {
        int diff = actualWeightG - estWeightG;

        // 标称重量为 0（数据没维护）时无法算比例，不能静默放过，交给人看
        if (estWeightG <= 0) {
            return new Result(estWeightG, actualWeightG, diff, 0, Action.MANUAL, 0L,
                    "标称重量未维护（0g），无法计算差异率，转人工复核");
        }

        int bp = (int) Math.round(diff * 10000.0 / estWeightG);

        if (bp > OVER_LIMIT_BP || bp < UNDER_LIMIT_BP) {
            return new Result(estWeightG, actualWeightG, diff, bp, Action.MANUAL, 0L,
                    "差异率 " + fmt(bp) + "，超出自动处理范围，转人工复核");
        }
        if (bp < -NORMAL_BP) {
            // 按比例退：订单行金额 ×（少掉的重量 / 标称重量），四舍五入到分
            long refundCent = Math.round(itemAmountCent * (double) (-diff) / estWeightG);
            return new Result(estWeightG, actualWeightG, diff, bp, Action.REFUND, refundCent,
                    "少称 " + (-diff) + "g（" + fmt(bp) + "），退款 " + refundCent + " 分");
        }
        if (bp > NORMAL_BP) {
            return new Result(estWeightG, actualWeightG, diff, bp, Action.OVER, 0L,
                    "超重 " + diff + "g（" + fmt(bp) + "），商家承担，不补款");
        }
        return new Result(estWeightG, actualWeightG, diff, bp, Action.NONE, 0L,
                "差异 " + fmt(bp) + "，在 ±5% 内不处理");
    }

    /** 万分比 → 百分比文本，例如 -1000 → "-10.0%" */
    public static String fmt(int bp) {
        return String.format("%.1f%%", bp / 100.0);
    }
}
