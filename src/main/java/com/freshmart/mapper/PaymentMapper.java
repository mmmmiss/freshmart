package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.PaymentPO;
import org.apache.ibatis.annotations.Mapper;

/** 支付流水 */
@Mapper
public interface PaymentMapper extends BaseMapper<PaymentPO> {
}
