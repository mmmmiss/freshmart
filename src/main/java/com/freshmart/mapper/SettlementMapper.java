package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SettlementPO;
import org.apache.ibatis.annotations.Mapper;

/** 对账单（按 履约日 × 自提点） */
@Mapper
public interface SettlementMapper extends BaseMapper<SettlementPO> {
}
