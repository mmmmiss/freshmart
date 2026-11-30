package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

/**
 * 配送路线
 * <p>表：delivery_route
 */
@Data
@TableName("delivery_route")
public class DeliveryRoutePO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 路线名称，如 城东1线 */
    private String name;

    /** 覆盖小区，逗号分隔 */
    private String communityList;

    private Integer sort;

    private Integer status;

}
