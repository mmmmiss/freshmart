package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.UserAddressPO;
import org.apache.ibatis.annotations.Mapper;

/** 收货地址 */
@Mapper
public interface UserAddressMapper extends BaseMapper<UserAddressPO> {
}
