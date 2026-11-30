-- V2：登录方式从「手机号+验证码」改为「手机号+密码」
-- 说明：V1 已经执行过，不能改；结构变更一律新增一个版本。
ALTER TABLE sys_user
    ADD COLUMN password VARCHAR(100) NOT NULL DEFAULT '' COMMENT 'BCrypt 密码哈希' AFTER nickname;
