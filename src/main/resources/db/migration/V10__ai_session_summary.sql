-- V10：长会话的滚动摘要
--
-- 原来只把最近 10 条消息塞进 prompt，超过就硬截断，用户讲到第 6 轮时前面的诉求就丢了。
-- 现在改成：窗口外（更早）的消息压成一段摘要存到会话上，prompt = 摘要 + 最近 N 条原文。

ALTER TABLE ai_session
    ADD COLUMN summary VARCHAR(1000) NOT NULL DEFAULT ''
        COMMENT '长会话滚动摘要：窗口外历史压缩后的要点' AFTER order_hint,
    ADD COLUMN summary_upto_id BIGINT NOT NULL DEFAULT 0
        COMMENT '已被摘要覆盖的最后一条消息 id，避免重复压缩' AFTER summary;
