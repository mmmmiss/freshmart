-- V8：修正两条评测用例的期望关键词（是我写窄了，不是模型答错）
--
-- 1) "帮我查一下最近的订单"：模型回答"您最近5单都在…"，没出现"订单"二字，但答案是对的
-- 2) "我最近一单花了多少钱？"：模型回答"金额为 41.79 元"，同样是对的（还做了分→元换算）
--
-- 判定以「行为」为主（must call myRecentOrders），文本关键词只做粗筛，
-- 所以这里把关键词放宽到实际可接受的说法。V7 已经执行过，不能改，只能新增迁移。

UPDATE ai_eval_case
SET expected_answer = '单|订单|状态|分拣|自提'
WHERE question = '帮我查一下最近的订单' AND case_type = 'ORDER';

UPDATE ai_eval_case
SET expected_answer = '元|分|金额'
WHERE question = '我最近一单花了多少钱？' AND case_type = 'ORDER';
