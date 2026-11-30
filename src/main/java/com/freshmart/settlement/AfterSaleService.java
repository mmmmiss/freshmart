package com.freshmart.settlement;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.common.lock.DistributedLock;
import com.freshmart.domain.po.AfterSaleOrderPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.mapper.AfterSaleOrderMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.settlement.dto.AfterSaleDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;

/**
 * 售后：用户申请 → 运营审核 → 审核通过自动生成退款单。
 * <p>售后单独立于订单状态机，不阻塞主流程（docs/01 §10）。
 *
 * <p>金额安全靠三层（按发现顺序）：
 * <ol>
 *   <li><b>幂等键</b>：同一份申请只落一张单；</li>
 *   <li><b>订单级锁</b>：同一张订单的申请/审核串行化，额度是"读-算-写"，不加锁就有并发超退窗口；</li>
 *   <li><b>额度双算</b>：申请时减「已退 + 在审」，审核时再按「已退 + 本单」复核一次。
 *       只算"已退"是不够的——两张待审核的售后单会各自通过。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AfterSaleService {

    /** 防连点闸门：同一份申请 5 秒内只放一个请求进来 */
    private static final String SUBMIT_GATE_PREFIX = "fm:as:submit:";
    private static final Duration SUBMIT_GATE_TTL = Duration.ofSeconds(5);
    /** 订单级锁：同一订单的额度计算必须串行 */
    private static final String ORDER_LOCK_PREFIX = "as:order:";

    private final AfterSaleOrderMapper asMapper;
    private final SaleOrderMapper orderMapper;
    private final RefundRecordMapper refundMapper;
    private final StringRedisTemplate redis;
    private final DistributedLock lock;
    private final TransactionTemplate tx;

    /**
     * 申请售后。
     *
     * <p>注意这里**不能**用 {@code @Transactional}：锁必须在事务外面。
     * 如果锁在事务里，方法返回时先放锁、事务才提交，第二个请求会拿到锁却看不到第一张单，
     * 额度照样算错。所以用 {@link TransactionTemplate} 把事务收进锁内部。
     */
    public String apply(Long userId, AfterSaleDTO dto) {
        SaleOrderPO order = orderMapper.selectOne(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getOrderNo, dto.getOrderNo()));
        if (order == null || !order.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "订单不存在");
        }
        if (!List.of("COMPLETED", "ARRIVED", "PARTIAL_COMPLETED").contains(order.getStatus())) {
            throw new BizException(ResultCode.ORDER_STATUS_ILLEGAL,
                    "订单当前状态 " + order.getStatus() + "，暂不支持售后");
        }
        if (dto.getAmountCent() == null || dto.getAmountCent() <= 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "申请金额必须大于 0");
        }

        // ---- 防连点：先查幂等键（最常见的双击靠它），再抢 5 秒 Redis 闸门 ----
        String idemKey = AfterSaleIdemKey.of(userId, dto.getRequestId(), dto.getOrderNo(),
                dto.getType(), dto.getAmountCent(), dto.getReason());
        AfterSaleOrderPO exists = findByIdemKey(idemKey);
        if (exists != null) {
            log.info("售后申请已存在，直接返回原单号 asNo={} key={}", exists.getAsNo(), idemKey);
            return exists.getAsNo();
        }
        String gateKey = SUBMIT_GATE_PREFIX + idemKey;
        if (!trySubmitGate(gateKey)) {
            throw new BizException(ResultCode.BIZ_ERROR, "这个售后正在提交，请勿重复点击");
        }

        try {
            String asNo = lock.callOrSkip(ORDER_LOCK_PREFIX + order.getId(), 3_000,
                    () -> tx.execute(status -> applyInTx(order, userId, dto, idemKey)));
            if (asNo == null) {
                throw new BizException(ResultCode.BIZ_ERROR, "该订单的售后正在提交，请稍后重试");
            }
            return asNo;
        } catch (RuntimeException e) {
            // 失败放行闸门，允许用户改参数重试
            redis.delete(gateKey);
            throw e;
        }
    }

    private String applyInTx(SaleOrderPO order, Long userId, AfterSaleDTO dto, String idemKey) {
        // 锁内再查一次：并发下另一个请求可能刚好提交完
        AfterSaleOrderPO dup = findByIdemKey(idemKey);
        if (dup != null) {
            return dup.getAsNo();
        }
        long refunded = sumActiveRefund(order.getId());
        long pending = sumOpenClaims(order.getId(), null);
        long available = AfterSaleQuota.available(order.getPayAmountCent(), refunded, pending);
        if (available <= 0) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    "该订单已全额申请或退款（实付 " + order.getPayAmountCent() + " 分，已退 " + refunded
                            + " 分，在审 " + pending + " 分），无法再次申请售后");
        }
        if (dto.getAmountCent() > available) {
            throw new BizException(ResultCode.PARAM_INVALID,
                    "申请金额超过可退额度（实付 " + order.getPayAmountCent() + " 分，已退 " + refunded
                            + " 分，在审 " + pending + " 分，最多还能退 " + available + " 分）");
        }

        AfterSaleOrderPO as = new AfterSaleOrderPO();
        as.setAsNo(BizNoGenerator.next("AS"));
        as.setOrderId(order.getId());
        as.setUserId(userId);
        as.setAsType(dto.getType());
        as.setReason(dto.getReason());
        as.setAmountCent(dto.getAmountCent());
        as.setIdemKey(idemKey);
        as.setStatus("INIT");
        as.setHandleRemark("");
        try {
            asMapper.insert(as);
        } catch (DuplicateKeyException e) {
            // 唯一索引兜底：多实例下闸门各在各的 Redis，最终还得数据库说话
            AfterSaleOrderPO winner = findByIdemKey(idemKey);
            if (winner != null) {
                return winner.getAsNo();
            }
            throw new BizException(ResultCode.BIZ_ERROR, "售后提交重复，请刷新后查看");
        }
        log.info("售后申请通过 asNo={} orderId={} amount={} 可退={}", as.getAsNo(), order.getId(),
                dto.getAmountCent(), available);
        return as.getAsNo();
    }

    /**
     * 审核：通过则生成退款单（金额=申请金额）。
     *
     * <p>这里必须**再复核一次额度**：申请时的校验挡不住"先提交两张、再逐张通过"。
     * 额度不足时不抛异常回滚（那会把驳回状态也滚掉），而是把这张单落成 REJECTED 让状态可查，
     * 由外层转成业务错误返回给运营。
     */
    public void audit(Long id, boolean approved, String remark) {
        AfterSaleOrderPO as = asMapper.selectById(id);
        if (as == null) {
            throw new BizException(ResultCode.NOT_FOUND, "售后单不存在");
        }
        Boolean ok = lock.callOrSkip(ORDER_LOCK_PREFIX + as.getOrderId(), 3_000,
                () -> tx.execute(status -> auditInTx(as, approved, remark)));
        if (ok == null) {
            throw new BizException(ResultCode.BIZ_ERROR, "该订单的售后正在处理，请稍后重试");
        }
        if (!ok) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "可退额度不足，该售后单已自动驳回（详情见处理备注）");
        }
    }

    private Boolean auditInTx(AfterSaleOrderPO as, boolean approved, String remark) {
        int rows = asMapper.update(null, Wrappers.<AfterSaleOrderPO>lambdaUpdate()
                .set(AfterSaleOrderPO::getStatus, approved ? "PROCESSING" : "REJECTED")
                .set(AfterSaleOrderPO::getHandleRemark, remark == null ? "" : remark)
                .set(AfterSaleOrderPO::getHandledAt, java.time.LocalDateTime.now())
                .eq(AfterSaleOrderPO::getId, as.getId())
                .eq(AfterSaleOrderPO::getStatus, "INIT"));
        if (rows == 0) {
            throw new BizException(ResultCode.BIZ_ERROR, "该售后单已处理过");
        }
        if (!approved) {
            return true;
        }

        SaleOrderPO order = orderMapper.selectById(as.getOrderId());
        long refunded = sumActiveRefund(order.getId());
        if (!AfterSaleQuota.allowOnAudit(order.getPayAmountCent(), refunded, as.getAmountCent())) {
            String why = "可退额度不足：实付 " + order.getPayAmountCent() + " 分，已退 " + refunded
                    + " 分，本单 " + as.getAmountCent() + " 分，自动驳回";
            asMapper.update(null, Wrappers.<AfterSaleOrderPO>lambdaUpdate()
                    .set(AfterSaleOrderPO::getStatus, "REJECTED")
                    .set(AfterSaleOrderPO::getHandleRemark, why)
                    .eq(AfterSaleOrderPO::getId, as.getId()));
            log.warn("售后审核自动驳回 asNo={} {}", as.getAsNo(), why);
            return false;
        }

        RefundRecordPO refund = new RefundRecordPO();
        refund.setRefundNo(BizNoGenerator.next("RF"));
        refund.setAfterSaleId(as.getId());
        refund.setOrderId(as.getOrderId());
        refund.setSourceType("AFTER_SALE");
        refund.setSourceNo(as.getAsNo());
        refund.setAmountCent(as.getAmountCent());
        refund.setStatus("INIT");
        refund.setRemark("售后退款：" + as.getReason());
        try {
            refundMapper.insert(refund);
        } catch (DuplicateKeyException e) {
            log.info("该售后单已生成退款单 asNo={}", as.getAsNo());
        }
        return true;
    }

    /** 已产生退款单的金额：INIT/PROCESSING 也算"钱已经承诺出去"，不能重复申请 */
    private long sumActiveRefund(Long orderId) {
        return refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                        .eq(RefundRecordPO::getOrderId, orderId)
                        .in(RefundRecordPO::getStatus, List.of("INIT", "PROCESSING", "SUCCESS")))
                .stream().mapToLong(r -> r.getAmountCent() == null ? 0L : r.getAmountCent()).sum();
    }

    /** 在审的售后申请金额（INIT 待审核 / PROCESSING 已通过待退款） */
    private long sumOpenClaims(Long orderId, Long excludeAsId) {
        return asMapper.selectList(Wrappers.<AfterSaleOrderPO>lambdaQuery()
                        .eq(AfterSaleOrderPO::getOrderId, orderId)
                        .in(AfterSaleOrderPO::getStatus, List.of("INIT", "PROCESSING"))
                        .ne(excludeAsId != null, AfterSaleOrderPO::getId, excludeAsId))
                .stream().mapToLong(a -> a.getAmountCent() == null ? 0L : a.getAmountCent()).sum();
    }

    /** 5 秒闸门：同一份申请在这一小段时间内只放一个请求进来 */
    private boolean trySubmitGate(String gateKey) {
        return Boolean.TRUE.equals(redis.opsForValue()
                .setIfAbsent(gateKey, "1", SUBMIT_GATE_TTL));
    }

    private AfterSaleOrderPO findByIdemKey(String idemKey) {
        return asMapper.selectOne(Wrappers.<AfterSaleOrderPO>lambdaQuery()
                .eq(AfterSaleOrderPO::getIdemKey, idemKey)
                .last("limit 1"));
    }

    public List<AfterSaleOrderPO> listByUser(Long userId) {
        return asMapper.selectList(Wrappers.<AfterSaleOrderPO>lambdaQuery()
                .eq(AfterSaleOrderPO::getUserId, userId)
                .orderByDesc(AfterSaleOrderPO::getId));
    }

    public List<AfterSaleOrderPO> listAll(String status) {
        return asMapper.selectList(Wrappers.<AfterSaleOrderPO>lambdaQuery()
                .eq(status != null && !status.isBlank(), AfterSaleOrderPO::getStatus, status)
                .orderByDesc(AfterSaleOrderPO::getId));
    }

    /** 运营看的列表：把订单号一起带上，否则只看到 orderId 没法处理 */
    public java.util.List<java.util.Map<String, Object>> listAllWithOrder(String status) {
        java.util.List<AfterSaleOrderPO> list = listAll(status);
        if (list.isEmpty()) {
            return java.util.List.of();
        }
        java.util.List<Long> orderIds = list.stream().map(AfterSaleOrderPO::getOrderId).distinct().toList();
        java.util.Map<Long, SaleOrderPO> orders = orderMapper.selectBatchIds(orderIds).stream()
                .collect(java.util.stream.Collectors.toMap(SaleOrderPO::getId, o -> o));

        java.util.List<java.util.Map<String, Object>> rows = new java.util.ArrayList<>();
        for (AfterSaleOrderPO as : list) {
            SaleOrderPO order = orders.get(as.getOrderId());
            java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("id", as.getId());
            m.put("asNo", as.getAsNo());
            m.put("orderNo", order == null ? "" : order.getOrderNo());
            m.put("orderStatus", order == null ? "" : order.getStatus());
            m.put("payAmountCent", order == null ? 0L : order.getPayAmountCent());
            m.put("asType", as.getAsType());
            m.put("reason", as.getReason());
            m.put("amountCent", as.getAmountCent());
            m.put("status", as.getStatus());
            m.put("handleRemark", as.getHandleRemark());
            m.put("createdAt", as.getCreatedAt());
            rows.add(m);
        }
        return rows;
    }
}
