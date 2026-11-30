package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SaleOrderPO;
import org.apache.ibatis.annotations.Mapper;

/** 订单 */
@Mapper
public interface SaleOrderMapper extends BaseMapper<SaleOrderPO> {
}
