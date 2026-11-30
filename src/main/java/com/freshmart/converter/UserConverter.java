package com.freshmart.converter;

import com.freshmart.domain.po.SysUserPO;
import com.freshmart.domain.vo.LoginVO;

/**
 * 用户相关转换。密码哈希永远不出现在 VO 里——这是引入 VO 最直接的理由。
 */
public final class UserConverter {

    private UserConverter() {
    }

    public static LoginVO toLoginVO(SysUserPO po, String token, long expiresIn) {
        return LoginVO.builder()
                .token(token)
                .expiresIn(expiresIn)
                .userId(po.getId())
                .nickname(po.getNickname())
                .phone(po.getPhone())
                .role(po.getRole() == null || po.getRole().isBlank() ? "USER" : po.getRole())
                .build();
    }
}
