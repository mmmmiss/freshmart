package com.freshmart.trade;

import com.freshmart.domain.po.OrderStatusLogPO;
import com.freshmart.mapper.OrderStatusLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 订单状态变更留痕：每次流转写一条，排查时能还原"谁在什么时候改的"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderLogService {

    private final OrderStatusLogMapper logMapper;

    public void record(Long orderId, String from, String to, String operator, String remark) {
        OrderStatusLogPO po = new OrderStatusLogPO();
        po.setOrderId(orderId);
        po.setFromStatus(from);
        po.setToStatus(to);
        po.setOperator(operator);
        po.setRemark(remark == null ? "" : remark);
        logMapper.insert(po);
        log.info("订单状态 {} -> {} orderId={} by={}", from, to, orderId, operator);
    }
}
