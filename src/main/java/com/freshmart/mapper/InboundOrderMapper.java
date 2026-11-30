package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.InboundOrderPO;
import org.apache.ibatis.annotations.Mapper;

/** 到货单 */
@Mapper
public interface InboundOrderMapper extends BaseMapper<InboundOrderPO> {
}
