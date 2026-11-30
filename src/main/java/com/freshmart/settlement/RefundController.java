package com.freshmart.settlement;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.Result;
import com.freshmart.domain.po.RefundRecordPO;
import com.freshmart.mapper.RefundRecordMapper;
import com.freshmart.settlement.vo.RefundVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "10-退款", description = "退款单查询与手动执行")
@RestController
@RequestMapping("/api/admin/refunds")
@RequiredArgsConstructor
public class RefundController {

    private final RefundService refundService;
    private final RefundRecordMapper refundMapper;

    @Operation(summary = "退款单列表", description = "status 可选：INIT / PROCESSING / SUCCESS / FAILED")
    @GetMapping
    public Result<List<RefundRecordPO>> list(@RequestParam(required = false) String status) {
        boolean has = status != null && !status.isBlank();
        return Result.ok(refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                .eq(has, RefundRecordPO::getStatus, status)
                .orderByDesc(RefundRecordPO::getId)
                .last("limit 100")));
    }

    @Operation(summary = "手动执行退款", description = "INIT/FAILED → PROCESSING → SUCCESS；模拟失败可写 Redis mockrefund:{refundNo}=FAIL")
    @PostMapping("/{refundNo}/execute")
    public Result<RefundVO> execute(@PathVariable String refundNo) {
        return Result.ok(refundService.execute(refundNo));
    }

    /**
     * 批量执行待退款：运营在对账前想"一次把积压的退款推完"，不必一张张点。
     * <p>幂等：内部逐笔走 INIT/FAILED → PROCESSING 的条件更新，重复点不会重复退。
     */
    @Operation(summary = "批量执行待退款", description = "扫 INIT/FAILED 的退款单逐笔执行，返回成功/失败数量")
    @PostMapping("/execute-pending")
    public Result<java.util.Map<String, Integer>> executePending(@RequestParam(defaultValue = "50") int limit) {
        int max = Math.min(Math.max(limit, 1), 200);
        java.util.List<RefundRecordPO> pending = refundMapper.selectList(Wrappers.<RefundRecordPO>lambdaQuery()
                .in(RefundRecordPO::getStatus, java.util.List.of("INIT", "FAILED"))
                .lt(RefundRecordPO::getRetryCount, 5)
                .orderByAsc(RefundRecordPO::getId)
                .last("limit " + max));
        int ok = 0;
        int failed = 0;
        for (RefundRecordPO r : pending) {
            try {
                RefundVO vo = refundService.execute(r.getRefundNo());
                if (vo.getMessage() != null && vo.getMessage().contains("退款成功")) {
                    ok++;
                } else {
                    failed++;
                }
            } catch (Exception e) {
                failed++;
            }
        }
        return Result.ok(java.util.Map.of("processed", pending.size(), "success", ok, "failed", failed));
    }
}