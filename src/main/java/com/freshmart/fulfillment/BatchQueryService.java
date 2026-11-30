package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.BatchItemPO;
import com.freshmart.domain.po.PickupBatchPO;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.fulfillment.vo.BatchVO;
import com.freshmart.mapper.BatchItemMapper;
import com.freshmart.mapper.PickupBatchMapper;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.ProductSkuMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/** 批次查询 */
@Service
@RequiredArgsConstructor
public class BatchQueryService {

    private final PickupBatchMapper batchMapper;
    private final BatchItemMapper batchItemMapper;
    private final PickupPointMapper pointMapper;
    private final ProductSkuMapper skuMapper;

    public List<BatchVO> list(LocalDate salesDate) {
        boolean hasDate = salesDate != null;
        List<PickupBatchPO> batches = batchMapper.selectList(Wrappers.<PickupBatchPO>lambdaQuery()
                .eq(hasDate, PickupBatchPO::getSalesDate, salesDate)
                .orderByDesc(PickupBatchPO::getId));
        return batches.stream().map(this::toVO).toList();
    }

    public BatchVO detail(Long batchId) {
        PickupBatchPO batch = batchMapper.selectById(batchId);
        if (batch == null) {
            throw new BizException(ResultCode.NOT_FOUND, "批次不存在");
        }
        BatchVO vo = toVO(batch);

        List<BatchItemPO> items = batchItemMapper.selectList(Wrappers.<BatchItemPO>lambdaQuery()
                .eq(BatchItemPO::getBatchId, batchId));
        vo.setItems(items.stream().map(i -> {
            BatchVO.ItemVO item = new BatchVO.ItemVO();
            item.setSkuId(i.getSkuId());
            ProductSkuPO sku = skuMapper.selectById(i.getSkuId());
            item.setSkuName(sku == null ? "" : sku.getName());
            item.setOrderQty(i.getOrderQty());
            item.setEstAmountCent(i.getEstAmountCent());
            item.setShortageQty(i.getShortageQty());
            return item;
        }).toList());
        return vo;
    }

    private BatchVO toVO(PickupBatchPO batch) {
        BatchVO vo = new BatchVO();
        vo.setId(batch.getId());
        vo.setBatchNo(batch.getBatchNo());
        vo.setSalesDate(batch.getSalesDate());
        vo.setPointId(batch.getPointId());
        vo.setStatus(batch.getStatus());
        vo.setOrderCount(batch.getOrderCount());
        vo.setItemQty(batch.getItemQty());
        vo.setClosedAt(batch.getClosedAt());
        PickupPointPO point = pointMapper.selectById(batch.getPointId());
        vo.setPointName(point == null ? "" : point.getName());
        return vo;
    }
}
