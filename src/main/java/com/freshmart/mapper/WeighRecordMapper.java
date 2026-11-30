package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.WeighRecordPO;
import org.apache.ibatis.annotations.Mapper;

/** 称重记录（差异金额的唯一计算依据） */
@Mapper
public interface WeighRecordMapper extends BaseMapper<WeighRecordPO> {
}
