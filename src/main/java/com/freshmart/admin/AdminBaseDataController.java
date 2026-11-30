package com.freshmart.admin;

import com.freshmart.common.Result;
import com.freshmart.domain.po.PickupPointPO;
import com.freshmart.domain.po.SysUserPO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "17-基础数据", description = "用户与自提点的查询、新增、启用停用")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminBaseDataController {

    private final AdminBaseDataService service;

    @Operation(summary = "用户列表", description = "keyword 可按手机号/昵称模糊查")
    @GetMapping("/users")
    public Result<List<SysUserPO>> users(@RequestParam(required = false) String keyword) {
        return Result.ok(service.users(keyword));
    }

    @Operation(summary = "新增用户", description = "默认密码 123456，登录后可用于演示")
    @PostMapping("/users")
    public Result<SysUserPO> createUser(@RequestParam String phone,
                                        @RequestParam(required = false) String nickname) {
        return Result.ok(service.createUser(phone, nickname));
    }

    @Operation(summary = "启用/停用用户", description = "status: 1 启用，0 停用")
    @PutMapping("/users/{id}/status")
    public Result<String> updateUserStatus(@PathVariable Long id, @RequestParam int status) {
        service.updateUserStatus(id, status);
        return Result.ok("ok");
    }

    @Operation(summary = "自提点列表")
    @GetMapping("/points")
    public Result<List<PickupPointPO>> points() {
        return Result.ok(service.points());
    }

    @Operation(summary = "新增自提点", description = "营业时间格式 HH:mm")
    @PostMapping("/points")
    public Result<PickupPointPO> createPoint(@RequestParam String name,
                                             @RequestParam(required = false) String community,
                                             @RequestParam(required = false) String address,
                                             @RequestParam(required = false) String leaderName,
                                             @RequestParam(required = false) String leaderPhone,
                                             @RequestParam(required = false) String openTime,
                                             @RequestParam(required = false) String closeTime) {
        return Result.ok(service.createPoint(name, community, address, leaderName, leaderPhone, openTime, closeTime));
    }

    @Operation(summary = "启用/停用自提点", description = "status: 1 启用，0 停用")
    @PutMapping("/points/{id}/status")
    public Result<String> updatePointStatus(@PathVariable Long id, @RequestParam int status) {
        service.updatePointStatus(id, status);
        return Result.ok("ok");
    }
}
