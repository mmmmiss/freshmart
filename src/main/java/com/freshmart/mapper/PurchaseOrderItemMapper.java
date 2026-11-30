package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.PurchaseOrderItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 采购单明细 */
@Mapper
public interface PurchaseOrderItemMapper extends BaseMapper<PurchaseOrderItemPO> {
}
