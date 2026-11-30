package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.DeliveryOrderPO;
import com.freshmart.domain.po.DeliveryStatusLogPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.SaleOrderPO;
import com.freshmart.fulfillment.dto.DriverDTO;
import com.freshmart.fulfillment.vo.DeliveryVO;
import com.freshmart.mapper.DeliveryOrderMapper;
import com.freshmart.mapper.DeliveryStatusLogMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.SaleOrderMapper;
import com.freshmart.trade.OrderStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 配送调度：批次 → 配送单 → 司机 → 发车 → 到达 → 签收。
 * <p>状态机（docs/02 §5）：PENDING → ASSIGNED → IN_TRANSIT → ARRIVED → SIGNED，异常可改派。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryService {

    private final DeliveryOrderMapper deliveryMapper;
    private final DeliveryStatusLogMapper logMapper;
    private final PickupBatchMapper batchMapper;
    private final PickupPointMapper pointMapper;
    private final SaleOrderMapper orderMapper;

    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO create(Long batchId) {
        PickupBatchPO batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BizException(ResultCode.NOT_FOUND, "批次不存在");
        }
        Long exists = deliveryMapper.selectCount(Wrappers.<DeliveryOrderPO>lambdaQuery()
                .eq(DeliveryOrderPO::getBatchId, batchId));
        if (exists != null && exists > 0) {
            throw new BizException(ResultCode.BIZ_ERROR, "该批次已生成配送单");
        }
        // 只有分拣完成的批次才能派车：PURCHASING（还没分拣）就发车，等于把没拣的货送出去
        if (!"SORTED".equals(batch.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "批次当前状态 " + batch.getStatus() + "，要等所有分拣任务完成后才能创建配送单");
        }

        DeliveryOrderPO po = new DeliveryOrderPO();
        po.setDeliveryNo("DL" + batch.getBatchNo());
        po.setBatchId(batchId);
        po.setPointId(batch.getPointId());
        po.setStatus("PENDING");
        po.setPlanArriveAt(LocalDateTime.now().plusHours(2));
        po.setAutoSigned(0);
        deliveryMapper.insert(po);
        return toVO(po);
    }

    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO assign(Long id, DriverDTO dto) {
        DeliveryOrderPO po = require(id);
        transit(po, "ASSIGNED", "派单给 " + dto.getDriverName());
        po.setDriverName(dto.getDriverName());
        po.setDriverPhone(dto.getDriverPhone());
        po.setStatus("ASSIGNED");
        deliveryMapper.updateById(po);
        return toVO(po);
    }

    /** 发车：配送单进入运输中，同自提点的订单一起变成 DELIVERING */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO depart(Long id) {
        DeliveryOrderPO po = require(id);
        transit(po, "IN_TRANSIT", "装车发车");

        int moved = orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .set(SaleOrderPO::getStatus, OrderStatus.DELIVERING)
                .eq(SaleOrderPO::getSalesDate, batchDate(po))
                .eq(SaleOrderPO::getPointId, po.getPointId())
                .eq(SaleOrderPO::getStatus, OrderStatus.SORTED));
        log.info("发车 deliveryNo={} 订单进入配送中 {} 笔", po.getDeliveryNo(), moved);
        return toVO(po);
    }

    /** 到达自提点：订单 DELIVERING → ARRIVED，用户可以来取了 */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO arrive(Long id) {
        DeliveryOrderPO po = require(id);
        transit(po, "ARRIVED", "到达自提点");
        po.setArrivedAt(LocalDateTime.now());
        deliveryMapper.updateById(po);

        orderMapper.update(null, Wrappers.<SaleOrderPO>lambdaUpdate()
                .set(SaleOrderPO::getStatus, OrderStatus.ARRIVED)
                .eq(SaleOrderPO::getSalesDate, batchDate(po))
                .eq(SaleOrderPO::getPointId, po.getPointId())
                .eq(SaleOrderPO::getStatus, OrderStatus.DELIVERING));
        return toVO(po);
    }

    /**
     * 标记配送异常。
     * <p>语义：**这趟送不到**，但货还在车上/还在点位上，没有丢也没有坏。
     * 常见原因：车辆故障、交通管制、雨雪封路、司机临时请假、超载需要分车。
     * 已经签收的单不能再标异常。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO exception(Long id, String remark) {
        DeliveryOrderPO po = require(id);
        if ("SIGNED".equals(po.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该配送单已签收，不能再标记异常");
        }
        transit(po, "EXCEPTION", remark == null ? "配送异常" : remark);
        return toVO(po);
    }

    /**
     * 改派：换一个师傅/车继续送。
     *
     * <p><b>为什么改派是安全的</b>：异常发生在"货还没交到自提点"之前，
     * 货一直在车上或点位上，订单状态没变（在途的仍是 `DELIVERING`，没发车的仍是 `SORTED`）。
     * 换人只是换执行者，不需要回滚任何订单/库存/资金动作。
     *
     * <p><b>什么时候不能改派</b>：
     * <ul>
     *   <li>已签收（`SIGNED`）——货已经交出去了</li>
     *   <li>货损/货丢——那条路走售后或报损，不是换个司机能解决的</li>
     * </ul>
     * 所以这里只允许从 `EXCEPTION` / `ASSIGNED` / `PENDING` 改派；
     * 在途（`IN_TRANSIT`）要先「标记异常」再改派——逼运营写清楚为什么改。
     */
    @Transactional(rollbackFor = Exception.class)
    public DeliveryVO reassign(Long id, DriverDTO dto, String reason) {
        DeliveryOrderPO po = require(id);
        String from = po.getStatus();
        if (!List.of("EXCEPTION", "ASSIGNED", "PENDING").contains(from)) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "当前状态「" + from + "」不能改派"
                            + ("IN_TRANSIT".equals(from) ? "，请先点「标记异常」说明原因" : ""));
        }
        String remark = "改派给 " + dto.getDriverName()
                + (reason == null || reason.isBlank() ? "" : "（原因：" + reason + "）");
        transit(po, "ASSIGNED", remark);
        po.setDriverName(dto.getDriverName());
        po.setDriverPhone(dto.getDriverPhone());
        po.setStatus("ASSIGNED");
        deliveryMapper.updateById(po);
        log.info("配送改派 deliveryNo={} {} -> {} 原因={}",
                po.getDeliveryNo(), from, dto.getDriverName(), reason);
        return toVO(po);
    }

    public List<DeliveryVO> list(Long batchId) {
        return deliveryMapper.selectList(Wrappers.<DeliveryOrderPO>lambdaQuery()
                        .eq(batchId != null, DeliveryOrderPO::getBatchId, batchId)
                        .orderByDesc(DeliveryOrderPO::getId))
                .stream().map(this::toVO).toList();
    }

    /** 订单全部签收后，配送单自动置为 SIGNED */
    @Transactional(rollbackFor = Exception.class)
    public void trySignDelivery(Long deliveryId) {
        DeliveryOrderPO po = deliveryMapper.selectById(deliveryId);
        if (po == null || "SIGNED".equals(po.getStatus())) {
            return;
        }
        Long remain = orderMapper.selectCount(Wrappers.<SaleOrderPO>lambdaQuery()
                .eq(SaleOrderPO::getSalesDate, batchDate(po))
                .eq(SaleOrderPO::getPointId, po.getPointId())
                .notIn(SaleOrderPO::getStatus, List.of(OrderStatus.COMPLETED, OrderStatus.PARTIAL_COMPLETED)));
        if (remain == null || remain == 0) {
            transit(po, "SIGNED", "全部订单已核销");
            po.setSignedAt(LocalDateTime.now());
            deliveryMapper.updateById(po);
        }
    }

    private LocalDate batchDate(DeliveryOrderPO po) {
        PickupBatchPO batch = batchMapper.selectById(po.getBatchId());
        return batch == null ? null : batch.getSalesDate();
    }

    private DeliveryOrderPO require(Long id) {
        DeliveryOrderPO po = deliveryMapper.selectById(id);
        if (po == null) {
            throw new BizException(ResultCode.NOT_FOUND, "配送单不存在");
        }
        return po;
    }

    private void transit(DeliveryOrderPO po, String to, String remark) {
        String from = po.getStatus();
        DeliveryStatusLogPO logPO = new DeliveryStatusLogPO();
        logPO.setDeliveryId(po.getId());
        logPO.setFromStatus(from);
        logPO.setToStatus(to);
        logPO.setOperator("SYSTEM");
        logPO.setRemark(remark);
        logMapper.insert(logPO);
        po.setStatus(to);
        deliveryMapper.updateById(po);
    }

    private DeliveryVO toVO(DeliveryOrderPO po) {
        DeliveryVO vo = new DeliveryVO();
        vo.setId(po.getId());
        vo.setDeliveryNo(po.getDeliveryNo());
        vo.setBatchId(po.getBatchId());
        vo.setPointId(po.getPointId());
        vo.setDriverName(po.getDriverName());
        vo.setDriverPhone(po.getDriverPhone());
        vo.setStatus(po.getStatus());
        vo.setPlanArriveAt(po.getPlanArriveAt());
        vo.setArrivedAt(po.getArrivedAt());
        vo.setSignedAt(po.getSignedAt());
        PickupPointPO point = pointMapper.selectById(po.getPointId());
        vo.setPointName(point == null ? "" : point.getName());
        return vo;
    }
}
