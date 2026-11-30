package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.PickupPointPO;
import org.apache.ibatis.annotations.Mapper;

/** 自提点 */
@Mapper
public interface PickupPointMapper extends BaseMapper<PickupPointPO> {
}
