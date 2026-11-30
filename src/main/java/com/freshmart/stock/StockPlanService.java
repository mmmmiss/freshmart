package com.freshmart.stock;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.ProductSkuPO;
import com.freshmart.domain.po.StockSkuPO;
import com.freshmart.domain.vo.SkuQtyVO;
import com.freshmart.mapper.ProductSkuMapper;
import com.freshmart.mapper.StockPlanMapper;
import com.freshmart.mapper.StockSkuMapper;
import com.freshmart.stock.dto.StockPlanDTO;
import com.freshmart.trade.BusinessCalendar;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 排产：给某个履约日的每个 SKU 定"明天卖多少"。
 *
 * <p>这是"库存由谁决定"的落点——<b>运营决定</b>，系统只负责给依据：
 * <ul>
 *   <li>{@code demandQty}：这一天已经有多少人下单（已经卖掉的硬需求，计划量不能低于它）</li>
 *   <li>{@code lastSoldQty}：上一个履约日同类商品实际卖了多少（经验值）</li>
 *   <li>{@code suggestQty}：系统建议值 = max(需求, 上期销量)，再留 20% 余量</li>
 * </ul>
 * 运营看到这三个数，再改 {@code planQty}，比"系统拍一个 50"靠谱得多。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockPlanService {

    /** 建议值在需求量上多留的比例（怕截单前又有人买） */
    private static final double SUGGEST_BUFFER = 1.2;

    private final ProductSkuMapper skuMapper;
    private final StockSkuMapper stockSkuMapper;
    private final StockPlanMapper planMapper;
    private final StockRedisService stockRedis;
    private final BusinessCalendar calendar;

    public List<Map<String, Object>> plans(LocalDate salesDate) {
        LocalDate date = salesDate != null ? salesDate : calendar.salesDate();
        List<ProductSkuPO> skus = skuMapper.selectList(Wrappers.<ProductSkuPO>lambdaQuery()
                .eq(ProductSkuPO::getStatus, 1)
                .orderByAsc(ProductSkuPO::getId));
        Map<Long, StockSkuPO> stock = new HashMap<>();
        stockSkuMapper.selectList(Wrappers.<StockSkuPO>lambdaQuery()
                        .eq(StockSkuPO::getSalesDate, date))
                .forEach(s -> stock.put(s.getSkuId(), s));
        Map<Long, Long> demand = toMap(planMapper.sumDemand(date));
        Map<Long, Long> lastSold = toMap(planMapper.sumCompleted(date.minusDays(1)));

        List<Map<String, Object>> rows = new ArrayList<>(skus.size());
        for (ProductSkuPO sku : skus) {
            StockSkuPO s = stock.get(sku.getId());
            long need = demand.getOrDefault(sku.getId(), 0L);
            long last = lastSold.getOrDefault(sku.getId(), 0L);
            long suggest = Math.max(need, last);
            suggest = (long) Math.ceil(suggest * SUGGEST_BUFFER);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("skuId", sku.getId());
            row.put("skuName", sku.getName());
            row.put("estWeightG", sku.getEstWeightG());
            row.put("priceCent", sku.getPriceCent());
            row.put("planQty", s == null ? 0 : s.getPlanQty());
            row.put("reservedQty", s == null ? 0 : s.getReservedQty());
            row.put("demandQty", need);
            row.put("lastSoldQty", last);
            row.put("suggestQty", suggest);
            rows.add(row);
        }
        return rows;
    }

    /** 批量保存计划量；幂等，返回实际写入的 SKU 数 */
    @Transactional(rollbackFor = Exception.class)
    public int save(LocalDate salesDate, List<StockPlanDTO> items) {
        LocalDate date = salesDate != null ? salesDate : calendar.salesDate();
        int saved = 0;
        for (StockPlanDTO dto : items) {
            StockSkuPO existing = stockSkuMapper.selectOne(Wrappers.<StockSkuPO>lambdaQuery()
                    .eq(StockSkuPO::getSalesDate, date)
                    .eq(StockSkuPO::getSkuId, dto.getSkuId()));
            int reserved = existing == null || existing.getReservedQty() == null ? 0 : existing.getReservedQty();
            if (dto.getPlanQty() < reserved) {
                throw new BizException(ResultCode.PARAM_INVALID,
                        "SKU " + dto.getSkuId() + " 已经预占 " + reserved + " 份，计划量不能小于这个数");
            }
            if (existing == null) {
                StockSkuPO po = new StockSkuPO();
                po.setSalesDate(date);
                po.setSkuId(dto.getSkuId());
                po.setPlanQty(dto.getPlanQty());
                po.setReservedQty(0);
                po.setInboundQty(0);
                po.setSortedQty(0);
                po.setSoldQty(0);
                stockSkuMapper.insert(po);
            } else {
                existing.setPlanQty(dto.getPlanQty());
                stockSkuMapper.updateById(existing);
            }
            // 计划量变了，Redis 里的可售数必须跟着变，否则用户看到的还是旧值
            stockRedis.evict(date, dto.getSkuId());
            saved++;
        }
        log.info("排产保存 salesDate={} 共 {} 个 SKU", date, saved);
        return saved;
    }

    private Map<Long, Long> toMap(List<SkuQtyVO> rows) {
        Map<Long, Long> map = new HashMap<>();
        rows.forEach(r -> map.put(r.getSkuId(), r.getQty() == null ? 0L : r.getQty()));
        return map;
    }
}
