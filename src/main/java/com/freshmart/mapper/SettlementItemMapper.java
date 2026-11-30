package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SettlementItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 对账明细（差额归因） */
@Mapper
public interface SettlementItemMapper extends BaseMapper<SettlementItemPO> {
}
