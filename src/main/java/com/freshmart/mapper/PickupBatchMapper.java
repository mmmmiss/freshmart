package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.PickupBatchPO;
import org.apache.ibatis.annotations.Mapper;

/** 集单批次 */
@Mapper
public interface PickupBatchMapper extends BaseMapper<PickupBatchPO> {
}
