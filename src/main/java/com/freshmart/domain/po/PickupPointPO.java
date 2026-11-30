package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Data;

/**
 * 自提点
 * <p>表：pickup_point
 */
@Data
@TableName("pickup_point")
public class PickupPointPO {

    /** 主键 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 自提点名称 */
    private String name;

    /** 所属小区 */
    private String community;

    /** 详细地址 */
    private String address;

    /** 团长姓名 */
    private String leaderName;

    /** 团长电话 */
    private String leaderPhone;

    /** 开始营业 */
    private LocalTime openTime;

    /** 结束营业 */
    private LocalTime closeTime;

    /** 1正常 0停用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
