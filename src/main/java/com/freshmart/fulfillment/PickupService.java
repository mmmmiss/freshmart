package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.DeliveryOrderPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.fulfillment.dto.PickupVerifyDTO;
import com.freshmart.mapper.DeliveryOrderMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.trade.OrderLogService;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 自提核销：用户到点出示 6 位码，自提点核销后订单完成。
 * <p>码为什么放 Redis：10 分钟有效、可自动过期，不需要建表；
 * 同时存 码→订单号、订单号→码 两个方向，方便"重发码"和"防止一码多用"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PickupService {

    private static final String CODE_KEY = "pickup:code:";
    private static final String ORDER_KEY = "pickup:order:";
    private static final Duration TTL = Duration.ofMinutes(10);

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final PickupBatchMapper batchMapper;
    private final DeliveryOrderMapper deliveryMapper;
    private final StringRedisTemplate redis;
    private final OrderLogService orderLogService;
    private final DeliveryService deliveryService;

    /** 生成自提码（同一订单重复调用会覆盖旧码） */
    public Map<String, Object> generateCode(Long userId, String orderNo) {
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, orderNo));
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!OrderStatus.ARRIVED.equals(order.getStatus())) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL,
                    "订单当前状态 " + order.getStatus() + "，还不能自提");
        }

        // 同一个订单重复取码：先把旧码失效，避免旧码还能核销
        String oldCode = redis.opsForValue().get(ORDER_KEY + orderNo);
        if (oldCode != null) {
            redis.delete(CODE_KEY + oldCode);
        }

        // 6 位码用 SETNX 抢占，撞码就重试：一码一单，绝不覆盖别人的码
        String code = null;
        for (int i = 0; i < 20; i++) {
            String candidate = String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000));
            Boolean ok = redis.opsForValue().setIfAbsent(CODE_KEY + candidate, orderNo, TTL);
            if (Boolean.TRUE.equals(ok)) {
                code = candidate;
                break;
            }
        }
        if (code == null) {
            throw new BizException(ResultCode.SYSTEM_ERROR, "生成自提码失败，请稍后重试");
        }
        redis.opsForValue().set(ORDER_KEY + orderNo, code, TTL);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("orderNo", orderNo);
        result.put("code", code);
        result.put("expireSeconds", TTL.toSeconds());
        return result;
    }

    /** 自提点核销：校验码 → 订单完成 → 配送单可能自动签收 */
    @Transactional(rollbackFor = Exception.class)
    public void verify(PickupVerifyDTO dto) {
        String orderNo = redis.opsForValue().get(CODE_KEY + dto.getCode());
        if (orderNo == null) {
            throw new BizException(ResultCode.BIZ_ERROR, "自提码错误或已过期");
        }
        if (!orderNo.equals(dto.getOrderNo())) {
            throw new BizException(ResultCode.BIZ_ERROR, "自提码与订单不匹配");
        }

        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, dto.getOrderNo()));
        if (order == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }

        // 有缺货行的订单不能算"完整完成"，要落到 PARTIAL_COMPLETED——
        // 这是生鲜"部分履约"的落点，用户拿到了一部分货、另一部分已退款
        boolean hasShortage = itemMapper.selectCount(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getOrderId, order.getId())
                .eq(SaleOrderItemPO::getStatus, "SHORTAGE")) > 0;
        String target = hasShortage ? OrderStatus.PARTIAL_COMPLETED : OrderStatus.COMPLETED;

        int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .set(SaleOrderPO::getStatus, target)
                .eq(SaleOrderPO::getId, order.getId())
                .eq(SaleOrderPO::getStatus, OrderStatus.ARRIVED));
        if (rows == 0) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL, "订单状态不允许签收: " + order.getStatus());
        }

        orderLogService.record(order.getId(), OrderStatus.ARRIVED, target, "PICKUP",
                hasShortage ? "自提核销完成（含缺货行，按部分履约结单）" : "自提码核销完成");

        redis.delete(CODE_KEY + dto.getCode());
        redis.delete(ORDER_KEY + dto.getOrderNo());

        // 该自提点所有订单都核销完 → 配送单自动签收
        PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                .eq(PickupBatchPO::getSalesDate, order.getSalesDate())
                .eq(PickupBatchPO::getPointId, order.getPointId()));
        if (batch != null) {
            DeliveryOrderPO delivery = deliveryMapper.selectOne(Wrappers.<DeliveryOrderPO>lambdaQuery()
                    .eq(DeliveryOrderPO::getBatchId, batch.getId()));
            if (delivery != null) {
                deliveryService.trySignDelivery(delivery.getId());
            }
        }
        log.info("自提核销成功 orderNo={}", dto.getOrderNo());
    }

    /**
     * 超时未取自提 → 自动签收（docs/01 §9：T+1 00:00 未取自动签收，售后时效从自动签收时间起算）。
     *
     * <p>只处理"已经到了自提点、且履约日已经过去"的订单——还在路上的单不能签，
     * 否则用户没收到货、状态却变成已完成。
     *
     * <p>签收规则和人工核销一致：有缺货行落 `PARTIAL_COMPLETED`，否则 `COMPLETED`；
     * 条件更新保证和用户"刚好来取"的并发不会互相覆盖。
     *
     * @param before 只处理 salesDate ≤ before 的订单
     * @return 自动签收的笔数
     */
    @Transactional(rollbackFor = Exception.class)
    public int autoSignExpired(java.time.LocalDate before, int limit) {
        List<SaleOrderPO> arrived = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getStatus, OrderStatus.ARRIVED)
                .le(SaleOrderPO::getSalesDate, before)
                .orderByAsc(SaleOrderPO::getId)
                .last("limit " + limit));
        if (arrived.isEmpty()) {
            return 0;
        }

        java.util.Set<String> touched = new java.util.LinkedHashSet<>();
        int done = 0;
        for (SaleOrderPO order : arrived) {
            boolean hasShortage = itemMapper.selectCount(Wrappers.<SaleOrderItemPO>lambdaQuery()
                    .eq(SaleOrderItemPO::getOrderId, order.getId())
                    .eq(SaleOrderItemPO::getStatus, "SHORTAGE")) > 0;
            String target = hasShortage ? OrderStatus.PARTIAL_COMPLETED : OrderStatus.COMPLETED;

            int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                    .set(SaleOrderPO::getStatus, target)
                    .eq(SaleOrderPO::getId, order.getId())
                    .eq(SaleOrderPO::getStatus, OrderStatus.ARRIVED));
            if (rows == 0) {
                continue;   // 并发：用户刚好来核销了，跳过
            }
            orderLogService.record(order.getId(), OrderStatus.ARRIVED, target, "SYSTEM",
                    "超时未取自提，自动签收（代收）" + (hasShortage ? "，含缺货行按部分履约结单" : ""));
            touched.add(order.getSalesDate() + ":" + order.getPointId());
            done++;
        }

        // 这一批里的订单都签收了 → 配送单跟着自动签收
        for (String key : touched) {
            String[] parts = key.split(":");
            PickupBatchPO batch = batchMapper.selectOne(Wrappers.<PickupBatchPO>lambdaQuery()
                    .eq(PickupBatchPO::getSalesDate, java.time.LocalDate.parse(parts[0]))
                    .eq(PickupBatchPO::getPointId, Long.valueOf(parts[1])));
            if (batch == null) {
                continue;
            }
            DeliveryOrderPO delivery = deliveryMapper.selectOne(Wrappers.<DeliveryOrderPO>lambdaQuery()
                    .eq(DeliveryOrderPO::getBatchId, batch.getId()));
            if (delivery != null) {
                deliveryService.trySignDelivery(delivery.getId());
            }
        }

        if (done > 0) {
            log.info("超时未取自动签收 {} 笔（履约日 ≤ {}）", done, before);
        }
        return done;
    }
}
