package com.freshmart.ai;

import com.freshmart.common.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@Tag(name = "14-AI 运维", description = "知识库重建、评测集运行")
@RestController
@RequestMapping("/api/admin/ai")
@RequiredArgsConstructor
public class AiAdminController {

    private final KnowledgeService knowledgeService;
    private final EvalService evalService;

    @Operation(summary = "重建知识库", description = "把 ai_knowledge_doc 重新灌进向量库")
    @PostMapping("/knowledge/reload")
    public Result<Map<String, Integer>> reload() {
        return Result.ok(Map.of("docs", knowledgeService.reload()));
    }

    @Operation(summary = "运行评测集", description = "逐条提问并统计自动解决率")
    @PostMapping("/eval/run")
    public Result<Map<String, Object>> run() {
        return Result.ok(evalService.run());
    }

    @Operation(summary = "AI 是否已配置")
    @GetMapping("/status")
    public Result<Map<String, Object>> status() {
        return Result.ok(Map.of("configured", knowledgeService.isAiConfigured()));
    }
}
