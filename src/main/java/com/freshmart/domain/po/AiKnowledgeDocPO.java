package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 知识库原文（切片入向量库）
 * <p>表：ai_knowledge_doc
 */
@Data
@TableName("ai_knowledge_doc")
public class AiKnowledgeDocPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String title;

    /** RULE/FAQ/AFTER_SALE/DELIVERY */
    private String category;

    private String content;

    @Version
    private Integer version;

    private Integer status;

    private LocalDateTime createdAt;

}
