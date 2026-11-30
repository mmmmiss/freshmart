-- V13：采购单支持「多轮」——截单后新增需求可以补采
--
-- 原来 uk_date_supplier (sales_date, supplier_id) 唯一，意味着一家供应商一天只能有一张采购单，
-- 截单后再来的订单就没地方补货。改成 (sales_date, supplier_id, round_no)：
-- round_no = 1 是截单时自动生成的首采，2+ 是运营手动触发的补采。

ALTER TABLE purchase_order DROP INDEX uk_date_supplier;

ALTER TABLE purchase_order
    ADD COLUMN round_no INT NOT NULL DEFAULT 1 COMMENT '第几轮采购：1=截单首采，2+=补采' AFTER supplier_id;

ALTER TABLE purchase_order
    ADD UNIQUE KEY uk_date_supplier_round (sales_date, supplier_id, round_no);
