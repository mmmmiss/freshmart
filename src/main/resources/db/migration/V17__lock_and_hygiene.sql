-- V17：多实例互斥之后的一次"清账"
--   1) 退款补偿每 60 秒按 status 扫表，补上索引
--   2) 售后申请加幂等键（防连点 + 多实例去重），唯一索引兜底
--   3) 订单行 status 只有 varchar(16)，状态名一长就 Data too long；放宽到 32
--   4) 删掉恒为 1 的 accept_substitute（缺货已改成用户三选一，这个开关没有意义了）
--   5) 删掉从没被用过的 mq_consume_log（一致性走本地消息表，没有引入 MQ）

-- ---------- 1. 退款补偿的扫描索引 ----------
ALTER TABLE refund_record
    ADD KEY idx_status (status);

-- ---------- 2. 售后幂等键 ----------
ALTER TABLE after_sale_order
    ADD COLUMN idem_key VARCHAR(64) NULL COMMENT '幂等键：requestId 或业务内容摘要' AFTER amount_cent,
    ADD UNIQUE KEY uk_idem_key (idem_key);

-- ---------- 3. 状态列放宽 ----------
-- 曾经写 SUBSTITUTE_PENDING（18 字符）直接报 Data too long，列宽也是契约
ALTER TABLE sale_order_item
    MODIFY COLUMN status VARCHAR(32) NOT NULL DEFAULT 'NORMAL'
        COMMENT 'NORMAL/SHORTAGE/SUBSTITUTED/TO_SUBSTITUTE/RESHIPPED';

-- ---------- 4. 删掉恒为 1 的替换开关 ----------
-- 历史订单的值不再有意义：缺货处理已经改成用户三选一（换货/补发/退款）
ALTER TABLE sale_order
    DROP COLUMN accept_substitute;

-- ---------- 5. 删掉预留但从未启用的消息表 ----------
DROP TABLE IF EXISTS mq_consume_log;
