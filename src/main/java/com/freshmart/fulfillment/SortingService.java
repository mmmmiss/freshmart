package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.calc.WeighDiffCalculator;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.domain.po.SaleOrderItemPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.domain.po.SortingTaskPO;
import com.freshmart.domain.po.WeighRecordPO;
import com.freshmart.fulfillment.dto.WeighDTO;
import com.freshmart.fulfillment.vo.SortingTaskVO;
import com.freshmart.fulfillment.vo.WeighResultVO;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.mapper.SaleOrderItemMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.mapper.SortingTaskMapper;
import com.freshmart.mapper.WeighRecordMapper;
import com.freshmart.trade.OrderLogService;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 分拣与称重——生鲜项目区别于商城的最关键一段。
 * <p>规则（docs/01 §8）：
 * <ul>
 *   <li>差异率 |r| ≤ 5%      不处理</li>
 *   <li>r &lt; -5%（少称）   按比例退款</li>
 *   <li>r &gt; +5%（超重）    不补款，商家承担</li>
 *   <li>r &gt; +20% 或 &lt; -30%  转人工</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SortingService {

    private final PickupBatchMapper batchMapper;
    private final SaleOrderMapper orderMapper;
    private final SaleOrderItemMapper orderItemMapper;
    private final SortingTaskMapper taskMapper;
    private final WeighRecordMapper weighMapper;
    private final RefundRecordMapper refundMapper;
    private final ProductSkuMapper skuMapper;
    private final OrderLogService orderLogService;

    /** 为批次生成分拣任务：一个订单行一个任务，缺货行跳过（没有货可分） */
    @Transactional(rollbackFor = Exception.class)
    public int generate(Long batchId) {
        PickupBatchPO batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BizException(ResultCode.NOT_FOUND, "批次不存在");
        }

        List<SaleOrderPO> orders = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, batch.getSalesDate())
                .eq(SaleOrderPO::getPointId, batch.getPointId())
                .eq(SaleOrderPO::getStatus, OrderStatus.PAID));
        if (orders.isEmpty()) {
            return 0;
        }

        int created = 0;
        for (SaleOrderPO order : orders) {
            List<SaleOrderItemPO> items = orderItemMapper.selectList(Wrappers.<SaleOrderItemPO>lambdaQuery()
                    .eq(SaleOrderItemPO::getOrderId, order.getId()));
            for (SaleOrderItemPO item : items) {
                // 缺货行没有货可分；待替换行还没确定给什么货，都要等有结论再分拣
                if ("SHORTAGE".equals(item.getStatus())
                        || SubstituteService.PENDING.equals(item.getStatus())) {
                    continue;
                }
                Long exists = taskMapper.selectCount(Wrappers.<SortingTaskPO>lambdaQuery()
                        .eq(SortingTaskPO::getOrderItemId, item.getId()));
                if (exists != null && exists > 0) {
                    continue;
                }
                // 已替换的行，实际要拣的是替代品，不是原来那个 SKU
                Long goodsSkuId = item.getSubstituteSkuId() != null
                        ? item.getSubstituteSkuId() : item.getSkuId();
                SortingTaskPO task = new SortingTaskPO();
                task.setTaskNo("T" + batch.getBatchNo() + "-" + item.getId());
                task.setBatchId(batchId);
                task.setOrderId(order.getId());
                task.setOrderItemId(item.getId());
                task.setSkuId(goodsSkuId);
                task.setPlanQty(item.getQuantity());
                task.setStatus("PENDING");
                task.setAssigneeId(0L);
                task.setShortageQty(0);
                taskMapper.insert(task);
                created++;
            }
        }
        // 订单进入分拣中：状态机 PAID → SORTING
        List<SaleOrderPO> toSorting = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, batch.getSalesDate())
                .eq(SaleOrderPO::getPointId, batch.getPointId())
                .eq(SaleOrderPO::getStatus, OrderStatus.PAID));
        for (SaleOrderPO o : toSorting) {
            int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                    .set(SaleOrderPO::getStatus, OrderStatus.SORTING)
                    .eq(SaleOrderPO::getId, o.getId())
                    .eq(SaleOrderPO::getStatus, OrderStatus.PAID));
            if (rows == 1) {
                orderLogService.record(o.getId(), OrderStatus.PAID, OrderStatus.SORTING, "SYSTEM", "生成分拣任务");
            }
        }

        log.info("批次 {} 生成分拣任务 {} 个", batch.getBatchNo(), created);
        return created;
    }

    public List<SortingTaskVO> listTasks(Long batchId, String status) {
        boolean hasStatus = status != null && !status.isBlank();
        List<SortingTaskPO> tasks = taskMapper.selectList(Wrappers.<SortingTaskPO>lambdaQuery()
                .eq(batchId != null, SortingTaskPO::getBatchId, batchId)
                .eq(hasStatus, SortingTaskPO::getStatus, status)
                .orderByAsc(SortingTaskPO::getId));
        return tasks.stream().map(t -> {
            SortingTaskVO vo = new SortingTaskVO();
            vo.setId(t.getId());
            vo.setTaskNo(t.getTaskNo());
            vo.setBatchId(t.getBatchId());
            vo.setSkuId(t.getSkuId());
            vo.setPlanQty(t.getPlanQty());
            vo.setStatus(t.getStatus());
            vo.setFinishedAt(t.getFinishedAt());
            ProductSkuPO sku = skuMapper.selectById(t.getSkuId());
            vo.setSkuName(sku == null ? "" : sku.getName());
            SaleOrderPO order = orderMapper.selectById(t.getOrderId());
            vo.setOrderNo(order == null ? "" : order.getOrderNo());
            SaleOrderItemPO item = orderItemMapper.selectById(t.getOrderItemId());
            vo.setEstWeightG(item == null ? 0 : item.getEstWeightG());
            return vo;
        }).toList();
    }

    /**
     * 提交称重：算差异、判定处理方式、必要时生成退款单。
     * <p>幂等：任务已 DONE 直接拒绝；退款单以 (WEIGH, 订单号:行ID) 唯一键兜底。
     */
    @Transactional(rollbackFor = Exception.class)
    public WeighResultVO weigh(Long taskId, WeighDTO dto) {
        SortingTaskPO task = taskMapper.selectById(taskId);
        if (task == null) {
            throw new BizException(ResultCode.NOT_FOUND, "分拣任务不存在");
        }
        if ("DONE".equals(task.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该任务已称重完成");
        }
        SaleOrderItemPO item = orderItemMapper.selectById(task.getOrderItemId());
        if (item == null) {
            throw new BizException(ResultCode.NOT_FOUND, "订单行不存在");
        }

        int w0 = item.getEstWeightG() == null ? 0 : item.getEstWeightG();
        int w1 = dto.getActualWeightG();
        // 差异判定交给纯函数，便于单测（WeighDiffCalculatorTest）
        WeighDiffCalculator.Result calc = WeighDiffCalculator.calc(w0, w1,
                item.getItemAmountCent() == null ? 0L : item.getItemAmountCent());

        int diff = calc.diffG();
        int bp = calc.diffRateBp();
        String action = calc.action().name();
        long refundCent = calc.refundCent();
        String message = calc.message();

        WeighRecordPO record = new WeighRecordPO();
        record.setTaskId(taskId);
        record.setOrderItemId(item.getId());
        record.setEstWeightG(w0);
        record.setActualWeightG(w1);
        record.setDiffG(diff);
        record.setDiffRateBp(bp);
        record.setAction(action);
        record.setRefundCent(refundCent);
        record.setOperatorId(0L);
        weighMapper.insert(record);

        // 回写订单行实际重量与退款
        SaleOrderItemPO update = new SaleOrderItemPO();
        update.setId(item.getId());
        update.setActualWeightG(w1);
        update.setRefundCent((item.getRefundCent() == null ? 0 : item.getRefundCent()) + refundCent);
        orderItemMapper.updateById(update);

        task.setStatus("DONE");
        task.setFinishedAt(LocalDateTime.now());
        taskMapper.updateById(task);

        // 该批次任务全部完成 → 订单 SORTING → SORTED，批次也置为已分拣
        // 注意要排除 SKIPPED：缺货行的任务被作废后不该再算"没做完"，
        // 否则批次永远完不成、订单永远卡在 SORTING，配送和自提全部走不下去。
        Long remain = taskMapper.selectCount(Wrappers.<SortingTaskPO>lambdaQuery()
                .eq(SortingTaskPO::getBatchId, task.getBatchId())
                .notIn(SortingTaskPO::getStatus, List.of("DONE", "SKIPPED")));
        if (remain != null && remain == 0) {
            PickupBatchPO batch = batchMapper.selectById(task.getBatchId());
            if (batch != null) {
                List<SaleOrderPO> sorting = orderMapper.selectList(Wrappers.<SaleOrderPO>lambdaQuery()
                        .eq(SaleOrderPO::getSalesDate, batch.getSalesDate())
                        .eq(SaleOrderPO::getPointId, batch.getPointId())
                        .eq(SaleOrderPO::getStatus, OrderStatus.SORTING));
                for (SaleOrderPO o : sorting) {
                    int rows = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                            .set(SaleOrderPO::getStatus, OrderStatus.SORTED)
                            .eq(SaleOrderPO::getId, o.getId())
                            .eq(SaleOrderPO::getStatus, OrderStatus.SORTING));
                    if (rows == 1) {
                        orderLogService.record(o.getId(), OrderStatus.SORTING, OrderStatus.SORTED,
                                "SYSTEM", "批次分拣完成");
                    }
                }
                batch.setStatus("SORTED");
                batchMapper.updateById(batch);
                log.info("批次 {} 分拣完成", batch.getBatchNo());
            }
        }

        String refundNo = null;
        if (refundCent > 0) {
            SaleOrderPO order = orderMapper.selectById(task.getOrderId());
            RefundRecordPO refund = new RefundRecordPO();
            refund.setRefundNo(BizNoGenerator.next("RF"));
            refund.setOrderId(order.getId());
            refund.setSourceType("WEIGH");
            refund.setSourceNo(order.getOrderNo() + ":" + item.getId());
            refund.setAmountCent(refundCent);
            refund.setStatus("INIT");
            refund.setRemark("称重差异退款 " + item.getSkuName() + " 少 " + (-diff) + "g");
            try {
                refundMapper.insert(refund);
                refundNo = refund.getRefundNo();
            } catch (DuplicateKeyException e) {
                log.info("该订单行已生成过称重退款 orderNo={} itemId={}", order.getOrderNo(), item.getId());
            }
        }

        ProductSkuPO sku = skuMapper.selectById(task.getSkuId());
        return WeighResultVO.builder()
                .taskId(taskId)
                .taskNo(task.getTaskNo())
                .skuName(sku == null ? "" : sku.getName())
                .estWeightG(w0)
                .actualWeightG(w1)
                .diffG(diff)
                .diffRateBp(bp)
                .action(action)
                .refundCent(refundCent)
                .message(message)
                .refundNo(refundNo)
                .build();
    }
}
