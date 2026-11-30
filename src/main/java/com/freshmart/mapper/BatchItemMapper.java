package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.BatchItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 批次明细 */
@Mapper
public interface BatchItemMapper extends BaseMapper<BatchItemPO> {
}
