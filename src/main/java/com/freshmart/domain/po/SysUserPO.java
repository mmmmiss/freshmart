package com.freshmart.domain.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.baomidou.mybatisplus.annotation.Version;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * 用户
 * <p>表：sys_user
 */
@Data
@TableName("sys_user")
public class SysUserPO {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 手机号（唯一登录凭证） */
    private String phone;

    private String nickname;

    /** BCrypt 密码哈希 */
    /** 密码哈希：绝不能出现在任何接口响应里 */
    @JsonIgnore
    private String password;

    private String avatar;

    /** USER 普通用户 / ADMIN 运营（接口级权限靠它，见 SecurityConfig） */
    private String role;

    /** 1正常 0禁用 */
    private Integer status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

}
