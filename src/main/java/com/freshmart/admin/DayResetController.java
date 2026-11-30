package com.freshmart.admin;

import com.freshmart.common.BizException;
import com.freshmart.common.Result;
import com.freshmart.common.ResultCode;
import com.freshmart.mapper.DayResetMapper;
import com.freshmart.stock.StockRedisService;
import com.freshmart.trade.BusinessCalendar;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按履约日清空数据——**只给演示/联调用，真实系统不会开这个口子**。
 *
 * <p>为什么需要：分配是「按履约日全量、按支付时间先到先得」的，同一天里前面下的测试单
 * 一定会参与分配。想干净地跑一遍完整链路，就得能把这一天清空重来。
 *
 * <p>必须传 confirm=DELETE，防止误触。
 */
@Slf4j
@Tag(name = "99-测试工具", description = "按履约日清空数据，仅供演示")
@RestController
@RequestMapping("/api/admin/system")
@RequiredArgsConstructor
public class DayResetController {

    private final DayResetMapper mapper;
    private final StockRedisService stockRedis;
    private final BusinessCalendar calendar;

    @Operation(summary = "清空某个履约日的全部数据",
            description = "删订单/批次/采购/到货/分拣/退款/对账，并把库存的占用数清零；必须传 confirm=DELETE")
    @PostMapping("/reset-day")
    @Transactional(rollbackFor = Exception.class)
    public Result<Map<String, Integer>> resetDay(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate,
            @RequestParam(required = false) String confirm) {
        if (!"DELETE".equals(confirm)) {
            throw new BizException(ResultCode.PARAM_INVALID, "清空是危险操作，需要 confirm=DELETE");
        }
        LocalDate date = salesDate == null ? calendar.salesDate() : salesDate;

        Map<String, Integer> c = new LinkedHashMap<>();
        c.put("称重记录", mapper.weighRecords(date));
        c.put("对账明细", mapper.settlementItems(date));
        c.put("对账单", mapper.settlements(date));
        c.put("退款单", mapper.refunds(date));
        c.put("支付记录", mapper.payments(date));
        c.put("售后单", mapper.afterSales(date));
        c.put("订单状态日志", mapper.orderLogs(date));
        c.put("分拣任务", mapper.sortingTasks(date));
        c.put("到货明细", mapper.inboundItems(date));
        c.put("到货单", mapper.inboundOrders(date));
        c.put("采购明细", mapper.purchaseItems(date));
        c.put("采购单", mapper.purchaseOrders(date));
        c.put("配送状态日志", mapper.deliveryLogs(date));
        c.put("配送单", mapper.deliveries(date));
        c.put("批次明细", mapper.batchItems(date));
        c.put("批次", mapper.batches(date));
        c.put("订单明细", mapper.orderItems(date));
        c.put("订单", mapper.orders(date));
        c.put("预占流水", mapper.reserveLogs(date));
        c.put("库存行归零", mapper.resetStock(date));

        stockRedis.evictDay(date);

        log.warn("已清空履约日 {} 的全部业务数据：{}", date, c);
        return Result.ok(c);
    }
}
