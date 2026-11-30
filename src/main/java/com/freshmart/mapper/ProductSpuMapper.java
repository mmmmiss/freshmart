package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.ProductSpuPO;
import org.apache.ibatis.annotations.Mapper;

/** 商品SPU */
@Mapper
public interface ProductSpuMapper extends BaseMapper<ProductSpuPO> {
}
