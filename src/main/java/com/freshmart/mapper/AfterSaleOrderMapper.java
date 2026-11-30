package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.AfterSaleOrderPO;
import org.apache.ibatis.annotations.Mapper;

/** 售后单 */
@Mapper
public interface AfterSaleOrderMapper extends BaseMapper<AfterSaleOrderPO> {
}
