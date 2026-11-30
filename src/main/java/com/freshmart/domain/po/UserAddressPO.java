package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 收货地址
 * <p>表：user_address
 */
@Data
@TableName("user_address")
public class UserAddressPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String receiver;

    private String phone;

    private String community;

    private String detail;

    /** 默认关联自提点 */
    private Long pointId;

    private Integer isDefault;

    private LocalDateTime createdAt;

}
