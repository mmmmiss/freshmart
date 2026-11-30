package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.DeliveryRoutePO;
import org.apache.ibatis.annotations.Mapper;

/** 配送路线 */
@Mapper
public interface DeliveryRouteMapper extends BaseMapper<DeliveryRoutePO> {
}
