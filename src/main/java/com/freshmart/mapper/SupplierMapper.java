package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SupplierPO;
import org.apache.ibatis.annotations.Mapper;

/** 供应商 */
@Mapper
public interface SupplierMapper extends BaseMapper<SupplierPO> {
}
