package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.AiKnowledgeDocPO;
import org.apache.ibatis.annotations.Mapper;

/** 知识库原文（切片入向量库） */
@Mapper
public interface AiKnowledgeDocMapper extends BaseMapper<AiKnowledgeDocPO> {
}
