-- V4：购物车
-- 为什么用表而不是 Redis hash：面试里"购物车丢了怎么办"是必问，
-- 落库 + (user_id, sku_id) 唯一键能直接答"幂等加购、跨端同步"。
DROP TABLE IF EXISTS cart_item;
CREATE TABLE cart_item (
    id         BIGINT   NOT NULL AUTO_INCREMENT COMMENT '主键',
    user_id    BIGINT   NOT NULL COMMENT '用户',
    sku_id     BIGINT   NOT NULL COMMENT '商品 SKU',
    quantity   INT      NOT NULL DEFAULT 1 COMMENT '数量',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_sku (user_id, sku_id) COMMENT '同一用户同一 SKU 只有一条，加购走 upsert'
) ENGINE=InnoDB COMMENT='购物车';
