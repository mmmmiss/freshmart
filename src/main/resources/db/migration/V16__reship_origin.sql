-- V16：补发单要能反查回原单，才能"取消补发、在原单上退款"
--
-- 补发单是 0 元的履约凭证，钱一直在原单上。用户反悔时不能退补发单（0 元没得退），
-- 必须找到补发单、作废它、然后在**原单的那一行**上生成退款。
-- 靠 remark 里拼字符串反查太脆弱，直接记一列。

ALTER TABLE sale_order
    ADD COLUMN origin_order_no VARCHAR(32) NULL COMMENT '补发单来源的原订单号；普通订单为 NULL' AFTER remark;

CREATE INDEX idx_origin_order ON sale_order (origin_order_no);
