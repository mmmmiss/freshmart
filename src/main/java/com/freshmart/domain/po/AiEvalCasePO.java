package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * AI 评测集（自动解决率/幻觉率的分母）
 * <p>表：ai_eval_case
 */
@Data
@TableName("ai_eval_case")
public class AiEvalCasePO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String question;

    private String expectedAnswer;

    /** 期望命中的工具，空=只查知识 */
    private String expectedTool;

    /** ANSWER=规则类 / ORDER=订单类（必须调工具）/ REFUSE=知识库没有，应当如实拒答 */
    private String caseType;

    private Integer lastPassed;

    private Integer lastScore;

    private LocalDateTime createdAt;

}
