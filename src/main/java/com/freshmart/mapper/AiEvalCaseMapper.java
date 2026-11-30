package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.AiEvalCasePO;
import org.apache.ibatis.annotations.Mapper;

/** AI 评测集（自动解决率/幻觉率的分母） */
@Mapper
public interface AiEvalCaseMapper extends BaseMapper<AiEvalCasePO> {
}
