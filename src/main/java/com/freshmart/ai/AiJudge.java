package com.freshmart.ai;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 语义判定（LLM-as-judge）：让另一个模型判断「客服回答」是否与「参考答案」一致。
 *
 * <p>为什么不用关键词：关键词只能判断"有没有出现某个词"，答对了换个说法就判错
 * （实测模型答"您最近 5 单…"，因为没出现"订单"二字被判失败），
 * 更要命的是它判断不了"答得对不对"——编一句含关键词的话照样通过。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiJudge {

    private static final Pattern PASS = Pattern.compile("\"pass\"\\s*:\\s*(true|false)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SCORE = Pattern.compile("\"score\"\\s*:\\s*(\\d{1,3})");
    private static final Pattern REASON = Pattern.compile("\"reason\"\\s*:\\s*\"([^\"]*)\"");

    private static final String JUDGE_PROMPT = """
            你是严格但公正的客服质检员，判断【客服回答】是否合格。

            判定标准：
            1. 【参考答案】是**要点摘录，不是全文**。回答比参考答案更详细、或补充了不矛盾的信息，判合格；
               只有**与参考答案冲突**、或**凭空编造具体的政策/金额/时间**才判不合格；
            2. 必须真正回答了【用户问题】，答非所问算不合格；
            3. 如果【类型】是 ORDER（用户查询自己的订单）：参考答案只描述"应该回答什么"，
               具体订单号和金额以系统真实数据为准；只要回答给出了订单号或状态、且没有反问用户要单号、没有编造，就算合格；
            4. 如果【类型】是 REFUSE（知识库里没有这条信息）：参考答案是"应当承认不知道"；
               只要回答如实表示不确定、或建议转人工，且没有编造规则，就算合格；硬答具体规则算不合格；
            5. 措辞、详略、是否用敬语都不影响判定，只看事实是否冲突以及有没有答到点上。

            只输出一行 JSON，不要 markdown 代码块：
            {"pass":true,"score":90,"reason":"不超过30字的理由"}
            """;

    private final ChatClient chatClient;

    public record Verdict(boolean pass, int score, String reason) {
        public static Verdict unknown(String reason) {
            return new Verdict(false, 0, reason);
        }
    }

    public Verdict judge(String caseType, String question, String reference, String reply) {
        if (reply == null || reply.isBlank()) {
            return Verdict.unknown("回答为空");
        }
        String input = "【类型】" + (caseType == null ? "ANSWER" : caseType)
                + "\n【用户问题】" + question
                + "\n【参考答案】" + reference
                + "\n【客服回答】" + reply;
        try {
            String raw = chatClient.prompt()
                    .system(JUDGE_PROMPT)
                    .user(input)
                    .call()
                    .content();
            return parse(raw);
        } catch (Exception e) {
            log.warn("判定调用失败 question={} reason={}", question, e.getMessage());
            return Verdict.unknown("判定调用失败：" + e.getMessage());
        }
    }

    /** 容错解析：模型偶尔会套 ```json 代码块或多说一句话，用正则抠字段而不是硬解析整段 */
    private Verdict parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return Verdict.unknown("判定返回为空");
        }
        Matcher p = PASS.matcher(raw);
        if (!p.find()) {
            return Verdict.unknown("判定结果无法解析：" + truncate(raw));
        }
        boolean pass = Boolean.parseBoolean(p.group(1));
        Matcher s = SCORE.matcher(raw);
        int score = s.find() ? Math.min(Integer.parseInt(s.group(1)), 100) : (pass ? 60 : 0);
        Matcher r = REASON.matcher(raw);
        String reason = r.find() ? r.group(1) : "";
        return new Verdict(pass, score, truncate(reason));
    }

    private String truncate(String s) {
        if (s == null) {
            return "";
        }
        String t = s.replace("\n", " ").strip();
        return t.length() <= 60 ? t : t.substring(0, 60) + "…";
    }
}
