package com.freshmart.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.ai.dto.ChatDTO;
import com.freshmart.ai.vo.ChatVO;
import com.freshmart.common.BizException;
import com.freshmart.common.BizNoGenerator;
import com.freshmart.common.ResultCode;
import com.freshmart.domain.po.AiMessagePO;
import com.freshmart.domain.po.AiSessionPO;
import com.freshmart.mapper.AiMessageMapper;
import com.freshmart.mapper.AiSessionMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * AI 客服：RAG 查规则 + 工具查订单 + 多轮上下文 + 会话状态机。
 * <p>设计原则：
 * <ul>
 *   <li>先检索知识库，把命中片段塞进 system prompt，降低幻觉</li>
 *   <li>订单相关问题必须走工具，不让模型凭空编订单号，也**不让它反问用户要单号**</li>
 *   <li>把最近几轮对话带进上下文，否则"那我退的钱呢"这种指代它接不住</li>
 *   <li>答不出来就转人工，硬答比不答更糟</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiChatService {

    /** 带进上下文的原文窗口：最近 8 条（约 4 轮），更早的压成摘要 */
    private static final int HISTORY_WINDOW = 8;

    /** 滚动摘要最多多少字，超出让模型重压 */
    private static final int SUMMARY_MAX = 200;

    /** RAG 召回条数：知识库 30 条，取 5 条足够 */
    private static final int RAG_TOP_K = 5;

    private static final String SUMMARY_PROMPT = """
            你在压缩一段客服对话，供后续轮次继续使用。请输出不超过 200 字的要点，保留：
            1) 用户的核心诉求和已确认的事实（含订单号、日期、金额）；
            2) 已经给出的结论或承诺；
            3) 用户还没被解决的问题。
            不要编造，不要复述寒暄，直接输出一段话。
            """;

    private static final String SYSTEM_PROMPT = """
            你是「社区生鲜」的售后客服助手。请遵守：
            1. 只依据【知识库】和【工具返回结果】回答，不要编造规则、金额或订单信息；
               也不要补充知识库里没有的**渠道或时效细节**（例如短信/APP 推送、具体门店名、几点发货），
               这类细节一律以知识库原话为准；
            2. 只有用户在问**自己某一单**的具体进展（"我的订单""我买的东西到哪了""我那单能取了吗"）时，
               才调用 myRecentOrders，**绝对不要反问用户要订单号**；只有用户主动给出订单号时才用 queryOrder；
               问"怎么取货""自提码怎么用""几点截单"这类**规则流程**问题，直接查【知识库】作答，不要查订单；
            3. 用户用"这一单""刚才那个""那我退的钱呢"这类指代时，结合上面的对话历史理解，不要重复提问；
            4. 【知识库】里**完全没有相关条款**时才回答"这个我不太确定"并建议转人工；
               只要知识库里有相关条款，即使表述和用户问法不完全一致，也要依据它给出结论，
               不要因为"没提到原话"就推给人工；
            5. 回答控制在 3 句话以内，中文，不用 markdown 标题。
            """;

    private final ChatClient chatClient;
    private final AiTools aiTools;
    private final KnowledgeService knowledgeService;
    private final AiSessionMapper sessionMapper;
    private final AiMessageMapper messageMapper;

    public AiSessionPO createSession(Long userId, String orderHint) {
        AiSessionPO s = new AiSessionPO();
        s.setSessionNo(BizNoGenerator.next("S"));
        s.setUserId(userId);
        s.setStatus("ACTIVE");
        s.setOrderHint(null);
        sessionMapper.insert(s);
        return s;
    }

    public ChatVO chat(Long userId, Long sessionId, ChatDTO dto) {
        AiSessionPO session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "会话不存在");
        }
        if ("CLOSED".equals(session.getStatus())) {
            throw new BizException(ResultCode.BIZ_ERROR, "会话已结束，请新建会话");
        }

        if (!knowledgeService.isAiConfigured()) {
            String tip = "客服助手还没配置模型密钥（DASHSCOPE_API_KEY），暂时无法回答。";
            saveMessage(sessionId, "user", dto.getContent(), 0, 0);
            saveMessage(sessionId, "assistant", tip, 0, 0);
            return ChatVO.builder().reply(tip).status(session.getStatus()).build();
        }

        // 先拼上下文（此时本轮问题还没落库），再写入本轮问题
        List<Message> history = loadContext(session);
        saveMessage(sessionId, "user", dto.getContent(), 0, 0);

        long start = System.currentTimeMillis();
        AskResult result = ask(userId, dto.getContent(), history, session.getSummary());
        long cost = System.currentTimeMillis() - start;

        String reply = result.reply();
        if (reply != null && reply.contains("转人工")) {
            session.setStatus("WAITING_HUMAN");
            sessionMapper.updateById(session);
        }
        saveMessage(sessionId, "assistant", reply, 0, (int) cost);

        return ChatVO.builder()
                .reply(reply)
                .status(session.getStatus())
                .latencyMs(cost)
                .build();
    }

    /**
     * 一次问答：RAG + 多轮历史 + 工具调用。会话聊天和离线评测共用同一条链路，
     * 避免"评测时用一套 prompt、线上用另一套"这种自欺欺人的做法。
     *
     * @param history 最近几轮的对话（正序），可为空
     * @param summary 更早对话的滚动摘要，可为空
     */
    public AskResult ask(Long userId, String question, List<Message> history, String summary) {
        List<Document> hits = knowledgeService.search(question, RAG_TOP_K);
        if (log.isDebugEnabled()) {
            log.debug("RAG q={} hits={} titles={}", question, hits.size(),
                    hits.stream().map(d -> String.valueOf(d.getMetadata().get("title"))).toList());
        }
        // 带上标题：模型更容易分辨"这条讲的是截单还是营业时间"，减少把 22:00 取货说成截单时间这类串台
        String context = hits.isEmpty() ? "（无匹配知识）"
                : hits.stream()
                        .map(d -> "[" + d.getMetadata().getOrDefault("title", "知识") + "] " + d.getText())
                        .collect(Collectors.joining("\n---\n"));

        String system = SYSTEM_PROMPT + "\n【知识库】\n" + context;
        if (summary != null && !summary.isBlank()) {
            system = SYSTEM_PROMPT + "\n【更早对话的摘要】\n" + summary + "\n【知识库】\n" + context;
        }

        List<Message> messages = new ArrayList<>(history);
        messages.add(new UserMessage(question));

        ToolCallRecorder.begin();
        String reply;
        try {
            reply = chatClient.prompt()
                    .system(system)
                    .messages(messages)
                    .tools(aiTools)
                    .toolContext(Map.of("userId", userId))
                    .call()
                    .content();
        } catch (Exception e) {
            log.error("AI 调用失败", e);
            reply = "抱歉，客服服务暂时不可用（" + e.getMessage() + "）。你可以点击转人工。";
        }
        List<String> tools = ToolCallRecorder.end();

        return new AskResult(reply, tools);
    }

    /** @param toolsUsed 本次回复实际调用过的工具名 */
    public record AskResult(String reply, List<String> toolsUsed) {
    }

    public List<AiMessagePO> history(Long userId, Long sessionId) {
        AiSessionPO session = sessionMapper.selectById(sessionId);
        if (session == null || !session.getUserId().equals(userId)) {
            throw new BizException(ResultCode.NOT_FOUND, "会话不存在");
        }
        return messageMapper.selectList(Wrappers.<AiMessagePO>lambdaQuery()
                .eq(AiMessagePO::getSessionId, sessionId)
                .orderByAsc(AiMessagePO::getId));
    }

    /**
     * 拼上下文：窗口内保留原文，窗口外的历史压成摘要。
     *
     * <p>为什么不能简单截断：用户第 6 轮说"那就退了吧"，前面的订单号和诉求如果被截掉，
     * 模型只能再问一遍。摘要只压"更早的、还没压过"的部分，靠 {@code summary_upto_id} 去重，
     * 所以正常聊天不会每轮都触发一次额外调用。
     */
    private List<Message> loadContext(AiSessionPO session) {
        List<AiMessagePO> rows = messageMapper.selectList(Wrappers.<AiMessagePO>lambdaQuery()
                .eq(AiMessagePO::getSessionId, session.getId())
                .orderByAsc(AiMessagePO::getId));

        if (rows.size() <= HISTORY_WINDOW) {
            return toMessages(rows);
        }

        int cut = rows.size() - HISTORY_WINDOW;
        List<AiMessagePO> older = rows.subList(0, cut);
        List<AiMessagePO> recent = rows.subList(cut, rows.size());

        long upto = session.getSummaryUptoId() == null ? 0L : session.getSummaryUptoId();
        List<AiMessagePO> fresh = older.stream().filter(m -> m.getId() > upto).toList();
        if (!fresh.isEmpty()) {
            String merged = summarize(session.getSummary(), fresh);
            if (merged != null && !merged.isBlank()) {
                session.setSummary(trimTo(merged, SUMMARY_MAX));
                session.setSummaryUptoId(older.get(older.size() - 1).getId());
                sessionMapper.updateById(session);
            }
        }
        return toMessages(recent);
    }

    /** 把「之前的摘要 + 新的一段历史」压成一段新摘要；失败就保留旧摘要，不阻塞对话 */
    private String summarize(String previous, List<AiMessagePO> rows) {
        StringBuilder sb = new StringBuilder();
        if (previous != null && !previous.isBlank()) {
            sb.append("【之前的摘要】\n").append(previous).append("\n\n");
        }
        sb.append("【需要压缩的对话】\n");
        for (AiMessagePO m : rows) {
            String who = "user".equals(m.getRole()) ? "用户：" : "客服：";
            sb.append(who).append(m.getContent()).append("\n");
        }
        try {
            String summary = chatClient.prompt()
                    .system(SUMMARY_PROMPT)
                    .user(sb.toString())
                    .call()
                    .content();
            log.debug("会话 {} 摘要更新：{}", rows.get(0).getSessionId(), summary);
            return summary;
        } catch (Exception e) {
            log.warn("会话摘要生成失败，本轮沿用旧摘要: {}", e.getMessage());
            return previous;
        }
    }

    private List<Message> toMessages(List<AiMessagePO> rows) {
        List<Message> messages = new ArrayList<>(rows.size());
        for (AiMessagePO m : rows) {
            String content = m.getContent();
            if (content == null || content.isBlank()) {
                continue;
            }
            if ("user".equals(m.getRole())) {
                messages.add(new UserMessage(content));
            } else if ("assistant".equals(m.getRole())) {
                messages.add(new AssistantMessage(content));
            }
        }
        return messages;
    }

    private String trimTo(String text, int max) {
        String s = text.strip();
        return s.length() <= max ? s : s.substring(0, max);
    }

    private void saveMessage(Long sessionId, String role, String content, int tokens, int latencyMs) {
        AiMessagePO m = new AiMessagePO();
        m.setSessionId(sessionId);
        m.setRole(role);
        m.setContent(content == null ? "" : content);
        m.setTokens(tokens);
        m.setLatencyMs(latencyMs);
        messageMapper.insert(m);
    }
}
