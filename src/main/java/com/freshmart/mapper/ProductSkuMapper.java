package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.ProductSkuPO;
import org.apache.ibatis.annotations.Mapper;

/** 商品SKU */
@Mapper
public interface ProductSkuMapper extends BaseMapper<ProductSkuPO> {
}
