package com.freshmart.fulfillment;

import com.freshmart.common.Result;
import com.freshmart.fulfillment.dto.WeighDTO;
import com.freshmart.fulfillment.vo.SortingTaskVO;
import com.freshmart.fulfillment.vo.WeighResultVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@Tag(name = "08-分拣称重", description = "生成分拣任务、提交实称重量、按差异自动退款")
@RestController
@RequestMapping("/api/admin/sorting")
@RequiredArgsConstructor
public class SortingController {

    private final SortingService sortingService;

    @Operation(summary = "为批次生成分拣任务", description = "一个订单行一个任务，缺货行会跳过")
    @PostMapping("/generate")
    public Result<Map<String, Integer>> generate(@RequestParam Long batchId) {
        return Result.ok(Map.of("created", sortingService.generate(batchId)));
    }

    @Operation(summary = "分拣任务列表", description = "可按批次和状态过滤")
    @GetMapping("/tasks")
    public Result<List<SortingTaskVO>> tasks(@RequestParam(required = false) Long batchId,
                                             @RequestParam(required = false) String status) {
        return Result.ok(sortingService.listTasks(batchId, status));
    }

    @Operation(summary = "提交称重",
            description = "±5% 内不处理；少称按比例退款；超重不补款；超出 ±20%/-30% 转人工")
    @PostMapping("/tasks/{id}/weigh")
    public Result<WeighResultVO> weigh(@PathVariable Long id, @Valid @RequestBody WeighDTO dto) {
        return Result.ok(sortingService.weigh(id, dto));
    }
}
