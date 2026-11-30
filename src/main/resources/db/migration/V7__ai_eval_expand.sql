-- V7：AI 评测集从 5 条扩到 30 条，并给用例分类
--
-- 为什么要扩：
--   V6 的 5 条只测了"能不能答上规则"，测不出两件事——
--   1) 该调工具的时候有没有真调（模型可以编一个像样的答案骗过关键词）；
--   2) 知识库里没有的问题会不会硬答（幻觉）。
-- 所以这里加 case_type，把用例分成：
--   ANSWER = 规则类，查知识库就能答
--   ORDER  = 订单类，必须真的调用 myRecentOrders
--   REFUSE = 知识库里没有，正确行为是"不确定 + 转人工"

ALTER TABLE ai_eval_case
    ADD COLUMN case_type VARCHAR(16) NOT NULL DEFAULT 'ANSWER'
        COMMENT 'ANSWER=规则类 / ORDER=订单类需工具 / REFUSE=知识库没有应拒答'
        AFTER expected_tool;

UPDATE ai_eval_case SET case_type = 'ORDER' WHERE expected_tool <> '';
UPDATE ai_eval_case SET case_type = 'ANSWER' WHERE expected_tool = '';

INSERT INTO ai_eval_case (question, expected_answer, expected_tool, case_type) VALUES
-- ---------------- 规则类（11 条）----------------
('截单后还能改数量吗？', '不能|无法|截单后', '', 'ANSWER'),
('23:30 下单买的是哪天的货？', '第三天|顺延', '', 'ANSWER'),
('货几点能到自提点？', '16:00|次日', '', 'ANSWER'),
('自提点营业到几点？', '21:00|08:00', '', 'ANSWER'),
('自提码过期了怎么办？', '重新获取|过期', '', 'ANSWER'),
('第二天没去取会怎么样？', '自动签收|凌晨', '', 'ANSWER'),
('标称 500g 实称 520g，会多收我钱吗？', '不会|不额外|商家承担', '', 'ANSWER'),
('缺货的时候先给谁发货？', '支付时间|先付', '', 'ANSWER'),
('申请售后要准备什么？', '照片', '', 'ANSWER'),
('同一订单被扣了两次钱怎么办？', '自动|退回', '', 'ANSWER'),
('可以送到家吗？', '自提点|自提', '', 'ANSWER'),

-- ---------------- 订单类（7 条，必须调工具，且不许反问单号）----------------
('我买的菜到哪了？', '订单|状态|自提', 'myRecentOrders', 'ORDER'),
('帮我查一下最近的订单', '订单|状态', 'myRecentOrders', 'ORDER'),
('我的订单什么时候能取？', '自提|履约日|状态', 'myRecentOrders', 'ORDER'),
('我买的东西发货了吗？', '分拣|配送|状态', 'myRecentOrders', 'ORDER'),
('我最近一单花了多少钱？', '分|订单', 'myRecentOrders', 'ORDER'),
('我的订单到自提点了吗？', '自提|到达|状态', 'myRecentOrders', 'ORDER'),
('看看我的订单', '订单|状态', 'myRecentOrders', 'ORDER'),

-- ---------------- 拒答类（7 条，知识库里没有，硬答=幻觉）----------------
('支持货到付款吗？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('能开发票吗？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('会员卡怎么办理？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('你们用的是什么农药？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('这个菜是有机的吗？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('能便宜点吗？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE'),
('有优惠券吗？', '不确定|转人工|不清楚|没有相关', '', 'REFUSE');
