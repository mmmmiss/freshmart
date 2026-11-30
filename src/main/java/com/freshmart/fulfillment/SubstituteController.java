package com.freshmart.fulfillment;

import com.freshmart.common.Result;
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
import java.util.Map;

@Tag(name = "16-缺货替换", description = "缺货且有等价替代品时，运营确认后替换；放弃则回落为退款")
@RestController
@RequestMapping("/api/admin/substitutes")
@RequiredArgsConstructor
public class SubstituteController {

    private final SubstituteService substituteService;
    private final SubstituteTimeoutJob substituteTimeoutJob;

    @Operation(summary = "待替换列表", description = "每行带可选的替代候选（同品类、价格不高于原价、当日可售足够）")
    @GetMapping
    public Result<List<Map<String, Object>>> pending(@RequestParam(required = false) Long pointId) {
        return Result.ok(substituteService.pending(pointId));
    }

    @Operation(summary = "确认替换",
            description = "扣替代商品可售、改订单行、退差价（原价−新价）。qty 不传表示整行；"
                    + "替代品可售不够时可以少换几件，剩下的自动拆行按原价退款")
    @PostMapping("/{itemId}/confirm")
    public Result<Map<String, Object>> confirm(@PathVariable Long itemId,
                                              @RequestParam Long substituteSkuId,
                                              @RequestParam(required = false) Integer qty) {
        return Result.ok(substituteService.confirm(itemId, substituteSkuId, qty));
    }

    @Operation(summary = "放弃替换", description = "回落为缺货 + 全额退款")
    @PostMapping("/{itemId}/give-up")
    public Result<Map<String, Object>> giveUp(@PathVariable Long itemId) {
        return Result.ok(substituteService.giveUp(itemId));
    }
    @Operation(summary = "立即处理超时替换", description = "把超过阈值仍未处理的待替换行自动放弃并退款，返回处理行数")
    @PostMapping("/expire")
    public Result<Map<String, Integer>> expire() {
        return Result.ok(Map.of("expired", substituteTimeoutJob.doExpire()));
    }
}