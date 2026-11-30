package com.freshmart.fulfillment;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.PurchaseOrderItemPO;
import com.freshmart.domain.po.PurchaseOrderPO;
import com.freshmart.domain.po.SupplierPO;
import com.freshmart.domain.vo.SkuQtyVO;
import com.freshmart.fulfillment.vo.PurchaseOrderVO;
import com.freshmart.fulfillment.vo.PurchaseOverviewVO;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.PurchaseOrderItemMapper;
import com.freshmart.mapper.PurchaseOrderMapper;
import com.freshmart.mapper.StockPlanMapper;
import com.freshmart.mapper.SupplierMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** 采购单查询（给运营台用） */
@Service
@RequiredArgsConstructor
public class PurchaseOrderQueryService {

    private final PurchaseOrderMapper poMapper;
    private final PurchaseOrderItemMapper poItemMapper;
    private final SupplierMapper supplierMapper;
    private final StockPlanMapper stockPlanMapper;
    private final ProductSkuMapper skuMapper;

    public List<PurchaseOverviewVO> overview(LocalDate salesDate) {
        LocalDate date = salesDate != null ? salesDate : LocalDate.now();

        Map<Long, Long> demand = toMap(stockPlanMapper.sumDemandToDeliver(date));
        Map<Long, Long> purchased = toMap(stockPlanMapper.sumPurchased(date));
        Map<Long, Long> received = toMap(stockPlanMapper.sumReceived(date));

        TreeSet<Long> skuIds = new TreeSet<>();
        skuIds.addAll(demand.keySet());
        skuIds.addAll(purchased.keySet());
        if (skuIds.isEmpty()) {
            return List.of();
        }
        Map<Long, ProductSkuPO> skus = new HashMap<>();
        skuMapper.selectBatchIds(skuIds).forEach(s -> skus.put(s.getId(), s));

        List<PurchaseOverviewVO> rows = new ArrayList<>();
        for (Long skuId : skuIds) {
            PurchaseOverviewVO vo = new PurchaseOverviewVO();
            int d = demand.getOrDefault(skuId, 0L).intValue();
            int p = purchased.getOrDefault(skuId, 0L).intValue();
            int r = received.getOrDefault(skuId, 0L).intValue();
            int gap = p - d;
            vo.setSkuId(skuId);
            ProductSkuPO sku = skus.get(skuId);
            vo.setSkuName(sku == null ? "#" + skuId : sku.getName());
            vo.setDemandQty(d);
            vo.setPurchasedQty(p);
            vo.setReceivedQty(r);
            vo.setPendingQty(Math.max(p - r, 0));
            vo.setGapQty(gap);
            if (r >= d) {
                vo.setHint("已到够，可以直接分配");
            } else if (p >= d) {
                vo.setHint("还差 " + (d - r) + " 件待验收");
            } else {
                vo.setHint("买少了 " + (-gap) + " 件，去 ③ 页点「补采」");
            }
            rows.add(vo);
        }
        return rows;
    }

    private Map<Long, Long> toMap(List<SkuQtyVO> list) {
        Map<Long, Long> map = new HashMap<>();
        list.forEach(v -> map.merge(v.getSkuId(), v.getQty() == null ? 0L : v.getQty(), Long::sum));
        return map;
    }

    public List<PurchaseOrderVO> list(LocalDate salesDate) {
        boolean hasDate = salesDate != null;
        List<PurchaseOrderPO> list = poMapper.selectList(Wrappers.<PurchaseOrderPO>lambdaQuery()
                .eq(hasDate, PurchaseOrderPO::getSalesDate, salesDate)
                .orderByDesc(PurchaseOrderPO::getId));
        return list.stream().map(po -> {
            PurchaseOrderVO vo = new PurchaseOrderVO();
            vo.setId(po.getId());
            vo.setPoNo(po.getPoNo());
            vo.setSalesDate(po.getSalesDate());
            vo.setSupplierId(po.getSupplierId());
            vo.setStatus(po.getStatus());
            vo.setTotalAmountCent(po.getTotalAmountCent());
            SupplierPO s = supplierMapper.selectById(po.getSupplierId());
            vo.setSupplierName(s == null ? "" : s.getName());
            Long cnt = poItemMapper.selectCount(Wrappers.<PurchaseOrderItemPO>lambdaQuery()
                    .eq(PurchaseOrderItemPO::getPoId, po.getId()));
            vo.setItemCount(cnt == null ? 0 : cnt.intValue());
            return vo;
        }).toList();
    }
}
