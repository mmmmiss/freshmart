package com.freshmart.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.AiEvalCasePO;
import com.freshmart.mapper.AiEvalCaseMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 评测：用固定问题集跑一遍，算出「自动解决率」。
 *
 * <p>为什么必须有：简历上写"自动解决率 xx%"必须能被复算，
 * 否则就是拍脑袋的数字，面试官一追问就露馅。
 *
 * <p>判定分三层：
 * <ol>
 *   <li><b>语义</b>：另一个模型（{@link AiJudge}）判断回答与参考答案是否一致、是否答到点上；
 *       这是主判定，替代了早期"字符串包含关键词"的粗糙做法</li>
 *   <li><b>行为</b>：订单类必须真的调用了工具（{@link ToolCallRecorder}），
 *       否则模型可以不查库、编一句像样的话骗过语义判定</li>
 *   <li><b>相似度</b>（辅助指标，不参与通过与否）：参考答案与回答的 embedding 余弦相似度，
 *       用来观察"语义上到底靠不靠得住"</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EvalService {

    /** 评测用的固定账号：订单类用例需要真实数据，用种子用户 13800000001 */
    private static final long EVAL_USER_ID = 1L;

    private final AiEvalCaseMapper caseMapper;
    private final AiChatService aiChatService;
    private final KnowledgeService knowledgeService;
    private final AiJudge aiJudge;
    private final EmbeddingModel embeddingModel;

    public Map<String, Object> run() {
        if (!knowledgeService.isAiConfigured()) {
            return Map.of("error", "未配置 DASHSCOPE_API_KEY，无法评测");
        }
        List<AiEvalCasePO> cases = caseMapper.selectList(Wrappers.<AiEvalCasePO>lambdaQuery()
                .orderByAsc(AiEvalCasePO::getId));

        int passed = 0;
        double scoreSum = 0;
        double simSum = 0;
        int simCount = 0;
        Map<String, int[]> byType = new LinkedHashMap<>();
        Map<String, Double> scoreByType = new LinkedHashMap<>();
        Map<String, Double> simByType = new LinkedHashMap<>();
        List<Map<String, Object>> failures = new ArrayList<>();
        long start = System.currentTimeMillis();

        for (AiEvalCasePO c : cases) {
            String type = c.getCaseType() == null ? "ANSWER" : c.getCaseType();
            int[] bucket = byType.computeIfAbsent(type, k -> new int[2]);
            bucket[0]++;

            try {
                AiChatService.AskResult r = aiChatService.ask(EVAL_USER_ID, c.getQuestion(), List.of(), "");
                boolean toolOk = toolMatched(r.toolsUsed(), c.getExpectedTool());

                AiJudge.Verdict verdict = aiJudge.judge(type, c.getQuestion(), c.getExpectedAnswer(), r.reply());
                double similarity = similarity(c.getExpectedAnswer(), r.reply());
                if (similarity >= 0) {
                    simSum += similarity;
                    simCount++;
                    simByType.merge(type, similarity, Double::sum);
                }

                boolean ok = verdict.pass() && toolOk;
                c.setLastPassed(ok ? 1 : 0);
                c.setLastScore(verdict.score());
                caseMapper.updateById(c);

                scoreSum += verdict.score();
                scoreByType.merge(type, (double) verdict.score(), Double::sum);
                if (ok) {
                    passed++;
                    bucket[1]++;
                } else if (failures.size() < 8) {
                    Map<String, Object> f = new LinkedHashMap<>();
                    f.put("id", c.getId());
                    f.put("type", type);
                    f.put("question", c.getQuestion());
                    f.put("toolOk", toolOk);
                    f.put("expectedTool", c.getExpectedTool());
                    f.put("actualTools", r.toolsUsed());
                    f.put("judgePass", verdict.pass());
                    f.put("judgeScore", verdict.score());
                    f.put("judgeReason", verdict.reason());
                    f.put("similarity", round2(similarity));
                    f.put("reply", r.reply());
                    failures.add(f);
                }
            } catch (Exception e) {
                log.warn("评测用例执行失败 id={} reason={}", c.getId(), e.getMessage());
            }
        }

        int total = cases.size();
        double rate = total == 0 ? 0 : passed * 100.0 / total;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", total);
        result.put("passed", passed);
        result.put("rate", round1(rate));
        result.put("avgJudgeScore", total == 0 ? 0 : round1(scoreSum / total));
        result.put("avgSimilarity", simCount == 0 ? 0 : round2(simSum / simCount));
        result.put("byType", summary(byType, scoreByType, simByType));
        result.put("failures", failures);
        result.put("elapsedMs", System.currentTimeMillis() - start);
        result.put("note", "判定 = LLM 语义判定（AiJudge）通过 且（若指定了工具）确实调用了该工具；"
                + "embedding 余弦相似度只作参考指标，不参与通过与否");
        return result;
    }

    private Map<String, Object> summary(Map<String, int[]> byType,
                                        Map<String, Double> scoreByType,
                                        Map<String, Double> simByType) {
        Map<String, Object> out = new LinkedHashMap<>();
        byType.forEach((type, v) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("total", v[0]);
            m.put("passed", v[1]);
            m.put("rate", v[0] == 0 ? 0.0 : round1(v[1] * 100.0 / v[0]));
            m.put("avgScore", v[0] == 0 ? 0.0 : round1(scoreByType.getOrDefault(type, 0.0) / v[0]));
            double sim = simByType.getOrDefault(type, 0.0);
            m.put("avgSimilarity", sim == 0 ? 0.0 : round2(sim / v[0]));
            out.put(type, m);
        });
        return out;
    }

    /** 参考答案与回答的 embedding 余弦相似度；取不到就返回 -1（不计入平均） */
    private double similarity(String reference, String reply) {
        if (reference == null || reference.isBlank() || reply == null || reply.isBlank()) {
            return -1;
        }
        try {
            List<float[]> vectors = embeddingModel.embed(List.of(reference, reply));
            if (vectors.size() < 2) {
                return -1;
            }
            return cosine(vectors.get(0), vectors.get(1));
        } catch (Exception e) {
            log.debug("相似度计算失败: {}", e.getMessage());
            return -1;
        }
    }

    private double cosine(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) {
            return -1;
        }
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0 || nb == 0) {
            return -1;
        }
        return dot / (Math.sqrt(na) * Math.sqrt(nb));
    }

    private boolean toolMatched(List<String> actual, String expected) {
        if (expected == null || expected.isBlank()) {
            return true;
        }
        return actual != null && actual.contains(expected.trim());
    }

    private double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
