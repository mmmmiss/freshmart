package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SaleOrderItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 订单行（部分履约的最小单位） */
@Mapper
public interface SaleOrderItemMapper extends BaseMapper<SaleOrderItemPO> {
}
