package com.freshmart.auth;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.converter.UserConverter;
import com.freshmart.domain.dto.LoginDTO;
import com.freshmart.domain.po.SysUserPO;
import com.freshmart.domain.vo.LoginVO;
import com.freshmart.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final SysUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    public LoginVO login(LoginDTO dto) {
        SysUserPO user = userMapper.selectOne(
                Wrappers.<SysUserPO>lambdaQuery().eq(SysUserPO::getPhone, dto.getPhone()));

        // 用户不存在和密码错误返回同一个提示，避免手机号被枚举
        if (user == null || !passwordEncoder.matches(dto.getPassword(), user.getPassword())) {
            throw new BizException(ResultCode.UNAUTHORIZED, "手机号或密码错误");
        }
        if (user.getStatus() != null && user.getStatus() == 0) {
            throw new BizException(ResultCode.FORBIDDEN, "账号已被禁用");
        }

        String token = jwtUtil.generate(user.getId(), user.getPhone(), user.getRole());
        log.info("用户登录成功 userId={} phone={} role={}", user.getId(), user.getPhone(), user.getRole());
        return UserConverter.toLoginVO(user, token, jwtUtil.getTtlSeconds());
    }
}
