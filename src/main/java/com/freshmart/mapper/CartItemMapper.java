package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.CartItemPO;
import org.apache.ibatis.annotations.Mapper;

/** 购物车 */
@Mapper
public interface CartItemMapper extends BaseMapper<CartItemPO> {
}
