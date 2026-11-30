package com.freshmart.pay;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 模拟渠道查单：用 Redis 键模拟"渠道那边的真实状态"。
 * <p>约定：
 * <pre>
 *   mockpay:{payNo} = "SUCCESS:txn-xxx"  渠道已收款（回调可能丢了）
 *   mockpay:{payNo} = "NOTPAY"           渠道确认未支付
 *   mockpay:{payNo} = "TIMEOUT"          模拟查单超时
 *   key 不存在                            视为未支付
 * </pre>
 * 换真实渠道时，只替换这个类的实现，上层代码一行不用改。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MockPayChannelClient implements PayChannelClient {

    private static final String KEY_PREFIX = "mockpay:";

    private final StringRedisTemplate redis;

    @Override
    public PayQueryResult query(String payNo) {
        String v = redis.opsForValue().get(KEY_PREFIX + payNo);
        log.info("模拟查单 payNo={} 渠道返回={}", payNo, v);
        if (v == null) {
            return PayQueryResult.notPay();
        }
        if (v.startsWith("SUCCESS:")) {
            return PayQueryResult.paid(v.substring("SUCCESS:".length()));
        }
        if ("TIMEOUT".equals(v)) {
            return PayQueryResult.unknown("渠道查单超时");
        }
        return PayQueryResult.notPay();
    }
}
