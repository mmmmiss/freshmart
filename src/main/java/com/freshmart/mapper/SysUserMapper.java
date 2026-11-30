package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SysUserPO;
import org.apache.ibatis.annotations.Mapper;

/** 用户 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUserPO> {
}
