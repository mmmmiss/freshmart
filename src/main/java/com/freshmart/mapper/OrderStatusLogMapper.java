package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.OrderStatusLogPO;
import org.apache.ibatis.annotations.Mapper;

/** 订单状态变更留痕（排查+对账依据） */
@Mapper
public interface OrderStatusLogMapper extends BaseMapper<OrderStatusLogPO> {
}
