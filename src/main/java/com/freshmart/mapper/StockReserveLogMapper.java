package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.StockReserveLogPO;
import org.apache.ibatis.annotations.Mapper;

/** 库存流水（DB 为准，Redis 可重建） */
@Mapper
public interface StockReserveLogMapper extends BaseMapper<StockReserveLogPO> {
}
