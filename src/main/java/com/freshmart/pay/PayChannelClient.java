package com.freshmart.pay;

/**
 * 渠道查单接口（真实项目对应微信/支付宝的 trade query）。
 * <p>为什么要它：支付回调可能丢失，光靠回调会永远卡在"未支付"。
 * 关单前必须先问一次渠道"到底付没付"。
 */
public interface PayChannelClient {

    /**
     * @return 永不为 null；查询异常时返回 UNKNOWN，调用方必须"不关单、下轮再试"
     */
    PayQueryResult query(String payNo);

    /** 渠道查询结果：PAID / NOTPAY / UNKNOWN */
    record PayQueryResult(String status, String tradeNo, String message) {

        public static PayQueryResult paid(String tradeNo) {
            return new PayQueryResult("PAID", tradeNo, "已支付");
        }

        public static PayQueryResult notPay() {
            return new PayQueryResult("NOTPAY", null, "未支付");
        }

        public static PayQueryResult unknown(String msg) {
            return new PayQueryResult("UNKNOWN", null, msg);
        }

        public boolean isPaid() {
            return "PAID".equals(status);
        }

        public boolean isUnknown() {
            return "UNKNOWN".equals(status);
        }
    }
}
