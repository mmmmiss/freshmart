package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.IdempotentRecordPO;
import org.apache.ibatis.annotations.Mapper;

/** 幂等表 */
@Mapper
public interface IdempotentRecordMapper extends BaseMapper<IdempotentRecordPO> {
}
