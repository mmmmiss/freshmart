package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.DeliveryOrderPO;
import org.apache.ibatis.annotations.Mapper;

/** 配送单 */
@Mapper
public interface DeliveryOrderMapper extends BaseMapper<DeliveryOrderPO> {
}
