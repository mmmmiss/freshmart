package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.PurchaseOrderPO;
import org.apache.ibatis.annotations.Mapper;

/** 采购单 */
@Mapper
public interface PurchaseOrderMapper extends BaseMapper<PurchaseOrderPO> {
}
