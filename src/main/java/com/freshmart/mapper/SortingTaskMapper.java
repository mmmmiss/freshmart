package com.freshmart.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.freshmart.domain.po.SortingTaskPO;
import org.apache.ibatis.annotations.Mapper;

/** 分拣任务（一个订单行一个任务） */
@Mapper
public interface SortingTaskMapper extends BaseMapper<SortingTaskPO> {
}
