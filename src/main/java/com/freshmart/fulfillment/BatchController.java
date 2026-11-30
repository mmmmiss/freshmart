package com.freshmart.fulfillment;

import com.freshmart.common.BizException;
import com.freshmart.common.Result;
import com.freshmart.common.ResultCode;
import com.freshmart.common.lock.DistributedLock;
import com.freshmart.common.lock.JobLockKeys;
import com.freshmart.fulfillment.vo.BatchVO;
import com.freshmart.fulfillment.vo.CloseResultVO;
import com.freshmart.trade.BusinessCalendar;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;
import java.util.List;

@Tag(name = "06-截单集单", description = "把明天的订单聚合成自提点批次，并生成采购单")
@RestController
@RequestMapping("/api/admin/batches")
@RequiredArgsConstructor
public class BatchController {

    private final BatchService batchService;
    private final BatchQueryService batchQueryService;
    /** 默认履约日跟下单用同一个日历，避免 23:00 前后"看的"和"买的"差一天 */
    private final BusinessCalendar calendar;
    private final DistributedLock lock;

    @Operation(summary = "手动截单",
            description = "按履约日聚合 PAID 订单 → 生成自提点批次 + 按供应商生成采购单。同一履约日只能执行一次")
    @PostMapping("/close")
    public Result<CloseResultVO> close(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        LocalDate date = salesDate == null ? calendar.salesDate() : salesDate;
        // 和 23:00 的定时任务共用一把锁：手动点的时候正好撞上定时任务，等它跑完再截，
        // 而不是两边同时生成批次与采购单
        CloseResultVO r = lock.callOrSkip(JobLockKeys.batchClose(date), 5_000,
                () -> batchService.close(date));
        if (r == null) {
            throw new BizException(ResultCode.BIZ_ERROR,
                    "该履约日正在截单（定时任务或另一个请求），请稍后刷新查看");
        }
        return Result.ok(r);
    }

    @Operation(summary = "批次列表")
    @GetMapping
    public Result<List<BatchVO>> list(
            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate salesDate) {
        return Result.ok(batchQueryService.list(salesDate));
    }

    @Operation(summary = "补采", description = "按「新增需求 − 已有采购」再生成一轮采购单；没有新增需求就返回 0")
    @PostMapping("/{id}/replenish")
    public Result<Map<String, Object>> replenish(@PathVariable Long id) {
        return Result.ok(batchService.replenish(id));
    }

    @Operation(summary = "批次详情", description = "含每个 SKU 的预占量与缺货量")
    @GetMapping("/{id}")
    public Result<BatchVO> detail(@PathVariable Long id) {
        return Result.ok(batchQueryService.detail(id));
    }
}
