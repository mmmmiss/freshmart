package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.InboundItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 到货明细（actual < expect 即触发缺货分配） */
@Mapper
public interface InboundItemMapper extends BaseMapper<InboundItemPO> {
}
