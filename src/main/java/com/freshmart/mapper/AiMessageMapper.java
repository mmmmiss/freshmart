package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.AiMessagePO;
import org.apache.ibatis.annotations.Mapper;

/** AI 消息（latency/tokens 用于报指标） */
@Mapper
public interface AiMessageMapper extends BaseMapper<AiMessagePO> {
}
