package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.DeliveryStatusLogPO;
import org.apache.ibatis.annotations.Mapper;

/** 配送状态留痕 */
@Mapper
public interface DeliveryStatusLogMapper extends BaseMapper<DeliveryStatusLogPO> {
}
