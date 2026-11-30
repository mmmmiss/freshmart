-- V5：退款单增加来源单号 + 唯一键，把"重复退款"挡在数据库层
-- 背景：迟到支付/重复支付都会生成退款单，如果只靠代码判断"是否已生成过"，
--       并发或重试下仍可能插两条。加上 (source_type, source_no) 唯一键后，
--       数据库保证同一笔支付最多只能生成一条退款单。
ALTER TABLE refund_record
    ADD COLUMN source_type VARCHAR(16) NULL COMMENT '来源: LATE_PAY 迟到支付 / DUPLICATE_PAY 重复支付 / AFTER_SALE 售后' AFTER order_id,
    ADD COLUMN source_no VARCHAR(64) NULL COMMENT '来源单号（如 payNo），与 source_type 组成唯一键' AFTER source_type,
    ADD UNIQUE KEY uk_source (source_type, source_no);
