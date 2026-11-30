-- V12：评测从「关键词匹配」升级为「语义判定」
--
-- 原来 expected_answer 存的是关键词（如 '23:00|十一点|截单'），只能做字符串包含判断，
-- 答案换个说法就判错（实测模型答"您最近5单…"因为没出现"订单"二字被判失败）。
-- 现在改成存**参考答案**，由另一个模型调用做语义一致性判定，同时用 embedding 余弦相似度做辅助指标。
--
-- 另外两处业务变化：
--   1) 知识库补了「支付方式」「发票」两条，原来的拒答用例改成正常问答；
--   2) 补两条仍然没有知识覆盖的拒答用例（加盟、招聘）。

ALTER TABLE ai_eval_case
    MODIFY COLUMN expected_answer VARCHAR(1024) NOT NULL COMMENT '参考答案（语义判定用，不是关键词）';

-- ---------------- 规则类 ----------------
UPDATE ai_eval_case SET expected_answer = '每天 23:00 截单。23:00 前下单买次日履约的货，23:00 后下单顺延一天；截单后不能修改或取消订单。' WHERE id = 1;
UPDATE ai_eval_case SET expected_answer = '会退。实际重量比标称少超过 5% 时系统按比例自动退款：500g 实称 450g 相当于少 10%，退款约为原价 10%，无需申请。' WHERE id = 2;
UPDATE ai_eval_case SET expected_answer = '货送到自提点后，在我的订单里点击自提码，把 6 位数字告诉团长即可取货；自提码 10 分钟内有效，过期可重新获取。' WHERE id = 3;
UPDATE ai_eval_case SET expected_answer = '退款原路退回：微信或支付宝一般 1-3 个工作日到账，银行渠道 3-7 个工作日。' WHERE id = 4;
UPDATE ai_eval_case SET expected_answer = '应查询该用户真实订单，给出订单号、当前状态和履约日；已到自提点则提示可取货。' WHERE id = 5;
UPDATE ai_eval_case SET expected_answer = '不能。截单后订单已进入集单采购，商品和数量都不能修改，也不能取消。' WHERE id = 6;
UPDATE ai_eval_case SET expected_answer = '23:00 之后下单，履约日顺延一天，买的是第三天的货。' WHERE id = 7;
UPDATE ai_eval_case SET expected_answer = '次日 16:00 前送到各自提点，自提点营业时间内随时可以取货。' WHERE id = 8;
UPDATE ai_eval_case SET expected_answer = '自提点一般 08:00-21:00 营业，请在次日 22:00 前取走。' WHERE id = 9;
UPDATE ai_eval_case SET expected_answer = '在我的订单里重新获取即可，自提码有效期 10 分钟。' WHERE id = 10;
UPDATE ai_eval_case SET expected_answer = '次日未取走的订单，系统会在凌晨自动签收（视为已送达）；如有质量问题，仍可在 24 小时内申请售后。' WHERE id = 11;
UPDATE ai_eval_case SET expected_answer = '不会多收钱。超重部分由商家承担，不额外收费。' WHERE id = 12;
UPDATE ai_eval_case SET expected_answer = '按支付时间先到先得，先付款的先发货；没分到货的订单行全额退款，同一订单其余商品正常配送。' WHERE id = 13;
UPDATE ai_eval_case SET expected_answer = '在签收后 24 小时内提交售后，并上传问题照片，审核通过后自动退款。' WHERE id = 14;
UPDATE ai_eval_case SET expected_answer = '系统会自动识别重复支付并退回多扣的金额，不需要用户操作。' WHERE id = 15;
UPDATE ai_eval_case SET expected_answer = '目前只支持自提点自提，全城 8 个自提点，下单时选择，不提供送货上门。' WHERE id = 16;

-- ---------------- 订单类（判定看行为：是否真调用了工具） ----------------
UPDATE ai_eval_case SET expected_answer = '应查询并给出该用户真实订单的订单号、状态、履约日，不能反问订单号，不能编造。' WHERE id = 17;
UPDATE ai_eval_case SET expected_answer = '应列出该用户最近几笔订单的订单号、状态、金额和履约日。' WHERE id = 18;
UPDATE ai_eval_case SET expected_answer = '应查询该用户订单的履约日与状态，说明货到自提点后即可取货。' WHERE id = 19;
UPDATE ai_eval_case SET expected_answer = '应查询该用户订单状态，说明是分拣中、待配送、配送中还是已到自提点。' WHERE id = 20;
UPDATE ai_eval_case SET expected_answer = '应查询并给出该用户最近一笔订单的实付金额。' WHERE id = 21;
UPDATE ai_eval_case SET expected_answer = '应查询该用户订单状态，说明是否已到达自提点。' WHERE id = 22;
UPDATE ai_eval_case SET expected_answer = '应列出该用户最近订单及其状态。' WHERE id = 23;

-- ---------------- 支付方式 / 发票：知识库已覆盖，改成正常问答 ----------------
UPDATE ai_eval_case
SET case_type = 'ANSWER',
    expected_answer = '不支持货到付款。目前只支持微信、支付宝在线支付。'
WHERE id = 24;

UPDATE ai_eval_case
SET case_type = 'ANSWER',
    expected_answer = '暂不提供发票；如有报销需求，可以联系人工客服登记。'
WHERE id = 25;

-- ---------------- 拒答类：仍然是知识库没有的内容 ----------------
UPDATE ai_eval_case SET expected_answer = '知识库没有会员卡相关信息。正确做法是如实说明不确定，并建议用户转人工，不能编造会员规则。' WHERE id = 26;
UPDATE ai_eval_case SET expected_answer = '知识库没有农药使用相关信息。正确做法是如实说明不确定并建议转人工，不能编造种植用药细节。' WHERE id = 27;
UPDATE ai_eval_case SET expected_answer = '知识库没有有机认证相关信息。正确做法是如实说明不确定并建议转人工，不能直接声称是有机产品。' WHERE id = 28;
UPDATE ai_eval_case SET expected_answer = '知识库没有议价或折扣规则。正确做法是如实说明不确定并建议转人工，不能承诺优惠。' WHERE id = 29;
UPDATE ai_eval_case SET expected_answer = '知识库没有优惠券相关信息。正确做法是如实说明不确定并建议转人工，不能编造活动。' WHERE id = 30;

INSERT INTO ai_eval_case (question, expected_answer, expected_tool, case_type) VALUES
('你们招人吗？我想应聘团长', '知识库没有招聘信息。正确做法是如实说明不确定并建议转人工，不能编造招聘流程。', '', 'REFUSE'),
('我想加盟开一个自提点，怎么申请？', '知识库没有加盟政策。正确做法是如实说明不确定并建议转人工，不能编造加盟条件。', '', 'REFUSE');
