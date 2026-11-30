package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 消息（latency/tokens 用于报指标）
 * <p>表：ai_message
 */
@Data
@TableName("ai_message")
public class AiMessagePO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long sessionId;

    /** user/assistant/tool */
    private String role;

    private String content;

    /** 命中的工具及参数，用于评测 */
    private String toolCalls;

    private Integer tokens;

    private Integer latencyMs;

    private LocalDateTime createdAt;

}
