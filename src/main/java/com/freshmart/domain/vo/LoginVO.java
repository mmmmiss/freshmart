package com.freshmart.domain.vo;

import lombok.Builder;
import lombok.Data;

/**
 * 登录出参（VO：只暴露前端需要的字段，绝不带 password）。
 */
@Data
@Builder
public class LoginVO {

    /** 访问令牌，放到请求头 Authorization: Bearer {token} */
    private String token;

    /** 过期秒数 */
    private long expiresIn;

    private Long userId;
    private String nickname;
    private String phone;

    /** USER / ADMIN；前端据此决定能不能进运营台，后端还会再校验一次 */
    private String role;
}
