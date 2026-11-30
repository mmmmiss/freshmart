-- V18：接口级权限（角色隔离）
-- 之前只做了认证没做鉴权：任何登录用户都能调 /api/admin/**，等于把运营台完全敞开。
-- 这里补上最小可用的角色：USER / ADMIN，并把种子里的 13800000001 设为运营账号。

ALTER TABLE sys_user
    ADD COLUMN role VARCHAR(16) NOT NULL DEFAULT 'USER' COMMENT 'USER=普通用户 ADMIN=运营' AFTER avatar;

-- 演示用：13800000001 同时用于用户端与运营台，设为 ADMIN 后两端都能演示
UPDATE sys_user SET role = 'ADMIN' WHERE phone = '13800000001';
