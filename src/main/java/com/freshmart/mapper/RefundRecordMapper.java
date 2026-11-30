package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.RefundRecordPO;
import org.apache.ibatis.annotations.Mapper;

/** 退款流水（称重/缺货自动退款也走这里） */
@Mapper
public interface RefundRecordMapper extends BaseMapper<RefundRecordPO> {
}
