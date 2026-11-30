package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.InboundItemPO;
import com.freshmart.domain.po.InboundOrderPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.PurchaseOrderItemPO;
import com.freshmart.domain.po.PurchaseOrderPO;
import com.freshmart.fulfillment.dto.ReceiveDTO;
import com.freshmart.fulfillment.vo.AllocateResultVO;
import com.freshmart.fulfillment.vo.InboundVO;
import com.freshmart.mapper.InboundItemMapper;
import com.freshmart.mapper.InboundOrderMapper;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.PurchaseOrderItemMapper;
import com.freshmart.mapper.PurchaseOrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 到货验收：供应商送货过来，按采购单逐项点收。
 * <p>录入实收量之后立刻触发缺货分配——因为"到货多少"决定了"谁能拿到货"。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InboundService {

    private final InboundOrderMapper inboundMapper;
    private final InboundItemMapper inboundItemMapper;
    private final PurchaseOrderMapper poMapper;
    private final PurchaseOrderItemMapper poItemMapper;
    private final ProductSkuMapper skuMapper;
    private final AllocationService allocationService;
    private final com.freshmart.mapper.StockPlanMapper stockPlanMapper;

    /**
     * 这一天所有到货单的累计实收（按 SKU）。
     * <p>补采之后同一个 SKU 可能分几张采购单到货。如果只拿"当前这张单"的实收去分配，
     * 第二批货到的时候，第一批已经满足的订单会被重新算成缺货——所以统一用累计口径。
     */
    private Map<Long, Integer> cumulativeActual(java.time.LocalDate salesDate) {
        Map<Long, Integer> map = new HashMap<>();
        stockPlanMapper.sumReceived(salesDate).forEach(v ->
                map.put(v.getSkuId(), v.getQty() == null ? 0 : v.getQty().intValue()));
        return map;
    }

    /**
     * 按采购单创建到货单，预填"应收数量"。
     *
     * <p><b>一张采购单只能验收一次</b>。提交实收之后就不能再建到货单了——
     * 到货单代表"供应商这一次送货"，不是可以反复追加的台账。
     * 实收不足的部分由缺货分配处理（退款 / 等价替换），货真不够就再去 ③ 页补采一张新单。
     */
    @Transactional(rollbackFor = Exception.class)
    public InboundVO create(Long poId) {
        PurchaseOrderPO po = poMapper.selectById(poId);
        if (po == null) {
            throw new BizException(ResultCode.NOT_FOUND, "采购单不存在");
        }
        InboundOrderPO existing = inboundMapper.selectOne(Wrappers.<InboundOrderPO>lambdaQuery()
                .eq(InboundOrderPO::getPoId, poId)
                .orderByDesc(InboundOrderPO::getId)
                .last("limit 1"));
        if (existing != null) {
            if ("DONE".equals(existing.getStatus())) {
                throw new BizException(ResultCode.BIZ_ERROR,
                        "该采购单已经验收过了（" + existing.getInboundNo() + "），不能重复建到货单；"
                                + "实收不足的部分已按缺货处理（退款 / 等价替换），"
                                + "货真不够请去 ③ 页点「补采」新建一张采购单");
            }
            // 还没提交的，直接回到那一张，避免连点建出多张（幂等）
            return detail(existing.getId());
        }

        List<PurchaseOrderItemPO> poItems = poItemMapper.selectList(Wrappers.<PurchaseOrderItemPO>lambdaQuery()
                .eq(PurchaseOrderItemPO::getPoId, poId));
        InboundOrderPO inbound = new InboundOrderPO();
        inbound.setInboundNo("IN" + po.getPoNo());
        inbound.setPoId(poId);
        inbound.setSupplierId(po.getSupplierId());
        inbound.setStatus("CREATED");
        inbound.setOperatorId(0L);
        inboundMapper.insert(inbound);

        for (PurchaseOrderItemPO pi : poItems) {
            InboundItemPO item = new InboundItemPO();
            item.setInboundId(inbound.getId());
            item.setSkuId(pi.getSkuId());
            item.setExpectQty(pi.getPlanQty());
            item.setActualQty(0);
            item.setLossQty(0);
            item.setRemark("");
            inboundItemMapper.insert(item);
        }

        // 这里**不改采购单状态**：只是"建了一张待录实收的单"，货还没点收。
        // 状态推进放在 receive()，提交实收之后才变 RECEIVED。
        return detail(inbound.getId());
    }

    /** 录入实收 → 触发缺货分配 */
    @Transactional(rollbackFor = Exception.class)
    public AllocateResultVO receive(Long inboundId, ReceiveDTO dto) {
        InboundOrderPO inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BizException(ResultCode.NOT_FOUND, "到货单不存在");
        }
        if ("DONE".equals(inbound.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "该到货单已完成验收");
        }

        List<InboundItemPO> items = inboundItemMapper.selectList(Wrappers.<InboundItemPO>lambdaQuery()
                .eq(InboundItemPO::getInboundId, inboundId));
        Map<Long, InboundItemPO> bySku = new HashMap<>();
        items.forEach(i -> bySku.put(i.getSkuId(), i));

        Map<Long, Integer> actualBySku = new HashMap<>();
        for (ReceiveDTO.Item dtoItem : dto.getItems()) {
            InboundItemPO item = bySku.get(dtoItem.getSkuId());
            if (item == null) {
                throw new BizException(ResultCode.PARAM_INVALID, "到货单里没有该 SKU: " + dtoItem.getSkuId());
            }
            item.setActualQty(dtoItem.getActualQty());
            item.setLossQty(item.getExpectQty() - dtoItem.getActualQty());
            item.setRemark(dtoItem.getRemark() == null ? "" : dtoItem.getRemark());
            inboundItemMapper.updateById(item);
            actualBySku.put(dtoItem.getSkuId(), dtoItem.getActualQty());
        }

        inbound.setStatus("DONE");
        inbound.setReceivedAt(LocalDateTime.now());
        inboundMapper.updateById(inbound);

        PurchaseOrderPO po = poMapper.selectById(inbound.getPoId());
        // 提交即终态：这张采购单验收结束，不管实收有没有到齐。
        // 没到齐的部分不是"待补录"，而是缺货——由下面的分配去退款/替换。
        po.setStatus("RECEIVED");
        poMapper.updateById(po);

        // 到货即分配：用「这一天所有到货单的累计实收」决定谁能拿到货
        return allocationService.allocate(po.getSalesDate(), cumulativeActual(po.getSalesDate()));
    }

    /**
     * 按已经录入的实收量重跑一次分配。
     * <p>用途：运营先点了"生成分拣任务"再录到货，早期版本分配会空转（只认 PAID 状态），
     * 补好代码后需要能把这些历史数据重新分一次。幂等：已标缺货的行不会二次退款。
     */
    @Transactional(rollbackFor = Exception.class)
    public AllocateResultVO reallocate(Long inboundId) {
        InboundOrderPO inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BizException(ResultCode.NOT_FOUND, "到货单不存在");
        }
        List<InboundItemPO> items = inboundItemMapper.selectList(Wrappers.<InboundItemPO>lambdaQuery()
                .eq(InboundItemPO::getInboundId, inboundId));
        Map<Long, Integer> actualBySku = new HashMap<>();
        items.forEach(i -> actualBySku.put(i.getSkuId(), i.getActualQty() == null ? 0 : i.getActualQty()));

        PurchaseOrderPO po = poMapper.selectById(inbound.getPoId());
        if (po == null) {
            throw new BizException(ResultCode.NOT_FOUND, "到货单找不到对应采购单");
        }
        Map<Long, Integer> cumulative = cumulativeActual(po.getSalesDate());
        log.info("重新分配 inboundId={} salesDate={} 累计实收={}", inboundId, po.getSalesDate(), cumulative);
        return allocationService.allocate(po.getSalesDate(), cumulative);
    }

    public InboundVO detail(Long inboundId) {        InboundOrderPO inbound = inboundMapper.selectById(inboundId);
        if (inbound == null) {
            throw new BizException(ResultCode.NOT_FOUND, "到货单不存在");
        }
        InboundVO vo = new InboundVO();
        vo.setId(inbound.getId());
        vo.setInboundNo(inbound.getInboundNo());
        vo.setPoId(inbound.getPoId());
        vo.setSupplierId(inbound.getSupplierId());
        vo.setStatus(inbound.getStatus());
        vo.setReceivedAt(inbound.getReceivedAt());
        PurchaseOrderPO po = poMapper.selectById(inbound.getPoId());
        vo.setPoNo(po == null ? "" : po.getPoNo());

        vo.setItems(inboundItemMapper.selectList(Wrappers.<InboundItemPO>lambdaQuery()
                        .eq(InboundItemPO::getInboundId, inboundId)).stream()
                .map(i -> {
                    InboundVO.ItemVO item = new InboundVO.ItemVO();
                    item.setSkuId(i.getSkuId());
                    ProductSkuPO sku = skuMapper.selectById(i.getSkuId());
                    item.setSkuName(sku == null ? "" : sku.getName());
                    item.setExpectQty(i.getExpectQty());
                    item.setActualQty(i.getActualQty());
                    item.setLossQty(i.getLossQty());
                    return item;
                }).toList());
        return vo;
    }
}
