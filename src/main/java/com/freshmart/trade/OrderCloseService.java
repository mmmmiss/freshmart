package com.freshmart.trade;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.stock.StockRedisService;
import com.freshmart.stock.StockService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.List;

/**
 * 关单的原子动作，一笔一个事务。
 * <p>为什么拆出来：早期是"整批 200 单一个大事务"，一旦中间某单抛异常，
 * 前面已关的单会被一起回滚，库存和状态全乱。现在一单一个事务，互不影响。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderCloseService {

    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper itemMapper;
    private final StockService stockService;
    private final StockRedisService stockRedis;
    private final OrderLogService orderLogService;

    /**
     * 关闭一笔订单并释放库存。
     *
     * @return true = 本次关单成功；false = 状态已被别人改过（比如刚被支付），跳过
     */
    @Transactional(rollbackFor = Exception.class)
    public boolean closeOne(SaleOrderPO order) {
        int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .set(SaleOrderPO::getStatus, OrderStatus.CANCELLED)
                .eq(SaleOrderPO::getId, order.getId())
                .eq(SaleOrderPO::getStatus, OrderStatus.PENDING_PAY));
        if (rows == 0) {
            return false;
        }

        List<SaleOrderItemPO> items = itemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                .eq(SaleOrderItemPO::getOrderId, order.getId()));
        // 先落 DB（流水 + 账本），Redis 等事务提交后再放：
        // 事务回滚时才不用补偿缓存，而且不会被"重复释放"多放一次
        List<SaleOrderItemPO> released = new java.util.ArrayList<>();
        for (SaleOrderItemPO item : items) {
            boolean ok = stockService.releaseInDb(order.getSalesDate(), item.getSkuId(), item.getQuantity(),
                    order.getId(), order.getOrderNo(), item.getId());
            if (ok) {
                released.add(item);
            }
        }
        if (!released.isEmpty()) {
            LocalDate salesDate = order.getSalesDate();
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    for (SaleOrderItemPO item : released) {
                        stockRedis.release(salesDate, item.getSkuId(), item.getQuantity());
                    }
                }
            });
        }
        orderLogService.record(order.getId(), OrderStatus.PENDING_PAY, OrderStatus.CANCELLED,
                "SYSTEM", "支付超时自动关单并释放库存");
        return true;
    }
}
