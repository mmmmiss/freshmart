package com.freshmart.admin;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.common.BizException;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.SysUserPO;
import com.freshmart.mapper.PickupPointMapper;
import com.freshmart.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.List;

/**
 * 基础数据维护：用户与自提点。
 * <p>为什么要有：以前加一个测试账号、改一个自提点地址都得写 SQL，
 * 演示前"造点数据"成本太高。这里只做最小闭环：查、加、启用/停用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AdminBaseDataService {

    private static final String DEFAULT_PASSWORD = "123456";

    private final SysUserMapper userMapper;
    private final PickupPointMapper pointMapper;
    private final PasswordEncoder passwordEncoder;

    public List<SysUserPO> users(String keyword) {
        boolean has = keyword != null && !keyword.isBlank();
        return userMapper.selectList(Wrappers.<SysUserPO>lambdaQuery()
                .and(has, w -> w.like(SysUserPO::getPhone, keyword).or().like(SysUserPO::getNickname, keyword))
                .orderByAsc(SysUserPO::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public SysUserPO createUser(String phone, String nickname) {
        if (phone == null || phone.isBlank()) {
            throw new BizException(ResultCode.PARAM_INVALID, "手机号不能为空");
        }
        Long exists = userMapper.selectCount(Wrappers.<SysUserPO>lambdaQuery()
                .eq(SysUserPO::getPhone, phone.trim()));
        if (exists != null && exists > 0) {
            throw new BizException(ResultCode.PARAM_INVALID, "手机号已存在: " + phone);
        }
        SysUserPO user = new SysUserPO();
        user.setPhone(phone.trim());
        user.setNickname(nickname == null || nickname.isBlank() ? "用户" + phone.substring(Math.max(phone.length() - 4, 0)) : nickname.trim());
        user.setPassword(passwordEncoder.encode(DEFAULT_PASSWORD));
        user.setAvatar("");
        user.setStatus(1);
        userMapper.insert(user);
        log.info("新增用户 phone={} 默认密码={}", phone, DEFAULT_PASSWORD);
        return user;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateUserStatus(Long id, int status) {
        SysUserPO user = userMapper.selectById(id);
        if (user == null) {
            throw new BizException(ResultCode.NOT_FOUND, "用户不存在");
        }
        user.setStatus(status);
        userMapper.updateById(user);
    }

    public List<PickupPointPO> points() {
        return pointMapper.selectList(Wrappers.<PickupPointPO>lambdaQuery().orderByAsc(PickupPointPO::getId));
    }

    @Transactional(rollbackFor = Exception.class)
    public PickupPointPO createPoint(String name, String community, String address,
                                     String leaderName, String leaderPhone,
                                     String openTime, String closeTime) {
        if (name == null || name.isBlank()) {
            throw new BizException(ResultCode.PARAM_INVALID, "自提点名称不能为空");
        }
        PickupPointPO point = new PickupPointPO();
        point.setName(name.trim());
        point.setCommunity(community == null ? "" : community);
        point.setAddress(address == null ? "" : address);
        point.setLeaderName(leaderName == null ? "" : leaderName);
        point.setLeaderPhone(leaderPhone == null ? "" : leaderPhone);
        point.setOpenTime(parseTime(openTime, LocalTime.of(8, 0)));
        point.setCloseTime(parseTime(closeTime, LocalTime.of(21, 0)));
        point.setStatus(1);
        pointMapper.insert(point);
        log.info("新增自提点 {}（{}）", name, address);
        return point;
    }

    @Transactional(rollbackFor = Exception.class)
    public void updatePointStatus(Long id, int status) {
        PickupPointPO point = pointMapper.selectById(id);
        if (point == null) {
            throw new BizException(ResultCode.NOT_FOUND, "自提点不存在");
        }
        point.setStatus(status);
        pointMapper.updateById(point);
    }

    private LocalTime parseTime(String text, LocalTime fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            return LocalTime.parse(text.trim());
        } catch (Exception e) {
            throw new BizException(ResultCode.PARAM_INVALID, "时间格式应为 HH:mm，例如 08:00");
        }
    }
}
