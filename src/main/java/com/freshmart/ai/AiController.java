package com.freshmart.ai;

import com.freshmart.ai.dto.ChatDTO;
import com.freshmart.ai.vo.ChatVO;
import com.freshmart.common.CurrentUser;
import com.freshmart.common.Result;
import com.freshmart.domain.po.AiMessagePO;
import com.freshmart.domain.po.AiSessionPO;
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

@Tag(name = "13-AI 客服", description = "RAG 查规则 + 工具查订单 + 转人工")
@RestController
@RequestMapping("/api/c/ai")
@RequiredArgsConstructor
public class AiController {

    private final AiChatService aiChatService;

    @Operation(summary = "创建会话")
    @PostMapping("/sessions")
    public Result<Map<String, Object>> create(@RequestParam(required = false) String orderNo) {
        AiSessionPO s = aiChatService.createSession(CurrentUser.id(), orderNo);
        return Result.ok(Map.of("sessionId", s.getId(), "sessionNo", s.getSessionNo()));
    }

    @Operation(summary = "发送消息", description = "返回回复内容与会话状态；模型判断无法处理时状态转 WAITING_HUMAN")
    @PostMapping("/sessions/{id}/messages")
    public Result<ChatVO> chat(@PathVariable Long id, @Valid @RequestBody ChatDTO dto) {
        return Result.ok(aiChatService.chat(CurrentUser.id(), id, dto));
    }

    @Operation(summary = "会话历史")
    @GetMapping("/sessions/{id}")
    public Result<List<AiMessagePO>> history(@PathVariable Long id) {
        return Result.ok(aiChatService.history(CurrentUser.id(), id));
    }
}
