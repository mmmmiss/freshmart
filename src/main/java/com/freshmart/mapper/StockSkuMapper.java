package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.StockSkuPO;
import org.apache.ibatis.annotations.Mapper;

/** 日库存（可售量 = plan_qty - reserved_qty） */
@Mapper
public interface StockSkuMapper extends BaseMapper<StockSkuPO> {
}
