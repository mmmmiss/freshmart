package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.CategoryPO;
import org.apache.ibatis.annotations.Mapper;

/** 类目 */
@Mapper
public interface CategoryMapper extends BaseMapper<CategoryPO> {
}
