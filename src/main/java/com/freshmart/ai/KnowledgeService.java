package com.freshmart.ai;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.freshmart.domain.po.AiKnowledgeDocPO;
import com.freshmart.mapper.AiKnowledgeDocMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 知识库：ai_knowledge_doc 是原文，启动时切片灌入向量库。
 * <p>为什么启动时重建：内存向量库重启即丢，重建成本只有几十次 embedding 调用。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgeService {

    /** 领域词：用于向量召回的 LIKE 兜底（见 mergeKeywordHits） */
    private static final List<String> DOMAIN_TERMS = List.of(
            "截单", "自提码", "自提", "营业", "称", "重量", "超重", "缺货", "替换",
            "退款", "退钱", "售后", "配送", "签收", "超时", "重复支付", "转人工");

    private final AiKnowledgeDocMapper docMapper;

    @org.springframework.beans.factory.annotation.Value("${spring.ai.openai.api-key:}")
    private String apiKey;
    private final SimpleVectorStore vectorStore;

    private volatile boolean loaded = false;
    private final java.util.List<String> loadedIds = new java.util.ArrayList<>();

    /** 向量落盘路径：有文件就 load，没有才重建。30 条知识也要 30 次 embedding 调用，能省就省 */
    @org.springframework.beans.factory.annotation.Value("${business.ai-vector-file:./data/ai-vectors.json}")
    private String vectorFile;

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        try {
            log.info("启动诊断：cwd={} keyLength={}", System.getProperty("user.dir"), apiKey == null ? 0 : apiKey.length());
            if (!isAiConfigured()) {
                log.warn("未配置 DASHSCOPE_API_KEY，跳过知识库加载");
                return;
            }
            java.io.File file = new java.io.File(vectorFile);
            long dbCount = docMapper.selectCount(Wrappers.<AiKnowledgeDocPO>lambdaQuery()
                    .eq(AiKnowledgeDocPO::getStatus, 1));
            if (loadFromFile(file, dbCount)) {
                return;
            }
            int n = reload();
            log.info("知识库加载完成，共 {} 条（已落盘 {}）", n, file.getPath());
        } catch (Exception e) {
            log.warn("知识库加载失败（不影响主流程）: {}", e.getMessage());
        }
    }

    /**
     * 从本地向量文件加载；返回 false 表示需要重建。
     *
     * <p>三个必须校验的点，否则会拿旧向量去回答新知识：
     * <ol>
     *   <li>文件存在且能反序列化</li>
     *   <li>条数和库里一致（V11 加过 7 条知识，条数变了就得重建）</li>
     *   <li>内容指纹一致——条数没变但改了文案，靠 .stamp 文件里的摘要发现。
     *       表里没有 updated_at（只有 created_at），所以不能用 mtime 判断。</li>
     * </ol>
     *
     * <p>加载后要从库里把 id 列表补回到 loadedIds：Document 的 id 用的是 DB 主键
     * （见 {@link #toDocument}），这样下次 {@link #reload()} 的 delete 才能删干净。
     */
    private boolean loadFromFile(java.io.File file, long dbCount) {
        if (!file.isFile()) {
            return false;
        }
        try {
            List<AiKnowledgeDocPO> docs = activeDocs();
            if (docs.size() != dbCount) {
                log.info("向量文件条数({})与知识库({})不一致，重建", docs.size(), dbCount);
                return false;
            }
            String stamp = readStamp(file);
            if (stamp == null || !stamp.equals(fingerprint(docs))) {
                log.info("知识库内容与向量文件指纹不一致，重建");
                return false;
            }
            vectorStore.load(file);
            loadedIds.clear();
            docs.forEach(d -> loadedIds.add(String.valueOf(d.getId())));
            loaded = true;
            log.info("向量库从 {} 加载 {} 条，跳过 {} 次 embedding 调用", file.getPath(), docs.size(), docs.size());
            return true;
        } catch (Exception e) {
            log.warn("向量文件加载失败，改为重建：{}", e.getMessage());
            return false;
        }
    }

    private List<AiKnowledgeDocPO> activeDocs() {
        return docMapper.selectList(Wrappers.<AiKnowledgeDocPO>lambdaQuery()
                .eq(AiKnowledgeDocPO::getStatus, 1)
                .orderByAsc(AiKnowledgeDocPO::getId));
    }

    /** 内容指纹：按 id 排序后拼「id + 正文」，取 SHA-256 前 32 位。30 条算一次可以忽略 */
    private String fingerprint(List<AiKnowledgeDocPO> docs) {
        StringBuilder sb = new StringBuilder();
        docs.forEach(d -> sb.append(d.getId()).append('\u0001').append(d.getContent()).append('\n'));
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash).substring(0, 32);
        } catch (Exception e) {
            return String.valueOf(sb.length());
        }
    }

    private java.io.File stampFile(java.io.File vectorFile) {
        return new java.io.File(vectorFile.getPath() + ".stamp");
    }

    private String readStamp(java.io.File vectorFile) {
        try {
            java.io.File f = stampFile(vectorFile);
            return f.isFile() ? java.nio.file.Files.readString(f.toPath(),
                    java.nio.charset.StandardCharsets.UTF_8).trim() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private List<Document> allDocs() {
        return docMapper.selectList(Wrappers.<AiKnowledgeDocPO>lambdaQuery()
                        .eq(AiKnowledgeDocPO::getStatus, 1))
                .stream()
                .map(this::toDocument)
                .toList();
    }

    /**
     * 文档 id 用 DB 主键，不用随机 UUID。
     *
     * <p>这是"向量能落盘复用"的前提：重启从文件 load 回来以后，我们没法从向量库里
     * 反查 id 列表，但只要 id 规则是确定的（DB 主键），就能按库里的行重建 loadedIds，
     * reload 时的 delete 才不会漏删、也不会误删。
     */
    private Document toDocument(AiKnowledgeDocPO d) {
        return new Document(String.valueOf(d.getId()), d.getContent(),
                Map.of("title", d.getTitle(), "category", d.getCategory()));
    }

    public synchronized int reload() {
        List<AiKnowledgeDocPO> docs = docMapper.selectList(Wrappers.<AiKnowledgeDocPO>lambdaQuery()
                .eq(AiKnowledgeDocPO::getStatus, 1));
        if (docs.isEmpty()) {
            return 0;
        }
        List<Document> documents = docs.stream()
                .map(d -> new Document(String.valueOf(d.getId()), d.getContent(),
                        Map.of("title", d.getTitle(), "category", d.getCategory())))
                .toList();
        // 先删旧向量再灌，否则重复调用 reload 会让同一段知识出现多份，检索时互相挤占 topK
        if (!loadedIds.isEmpty()) {
            vectorStore.delete(new java.util.ArrayList<>(loadedIds));
            loadedIds.clear();
        }
        vectorStore.add(documents);
        documents.forEach(d -> loadedIds.add(d.getId()));
        loaded = true;
        saveToFile();
        return documents.size();
    }

    /** 把向量写成本地 JSON + 指纹；失败只记日志，不影响对话（下次启动重建就是了） */
    private void saveToFile() {
        try {
            java.io.File file = new java.io.File(vectorFile);
            java.io.File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                log.warn("创建向量目录失败：{}", parent);
                return;
            }
            vectorStore.save(file);
            // 指纹跟向量一起落盘：下次启动用它判断"知识库改了没改"（表里没有 updated_at）
            java.nio.file.Files.writeString(stampFile(file).toPath(), fingerprint(activeDocs()),
                    java.nio.charset.StandardCharsets.UTF_8);
            log.info("向量已落盘：{}（{} 字节）", file.getPath(), file.length());
        } catch (Exception e) {
            log.warn("向量落盘失败（下次启动会重建）：{}", e.getMessage());
        }
    }

    public List<Document> search(String query, int topK) {
        if (!loaded) {
            // 启动后几秒内向量库还在灌（30 条 embedding 大约 5 秒），这段时间里检索一定是空的。
            // 早期版本直接返回空 -> prompt 里写"（无匹配知识）" -> 模型只能答"不确定"，
            // 表现就是"刚启动时前几句话特别傻"。这里退回全量知识：宁可上下文长一点，
            // 也不要在窗口期胡答或拒答。
            List<Document> all = allDocs();
            log.debug("向量库未就绪，退回全量知识 {} 条", all.size());
            return all;
        }
        List<Document> hits = new java.util.ArrayList<>(vectorStore.similaritySearch(SearchRequest.builder()
                .query(query)
                .topK(topK)
                .build()));
        return mergeKeywordHits(query, hits, topK);
    }

    /**
     * 关键词兜底：中文短问句（"标称 500g 实称 450g 会退钱吗"）向量召回很不稳定，
     * 明明有「少称退款」这条知识却召回不到，模型就只能说"不确定"。
     * 知识库一共才十几条，用领域词做一次 LIKE 补漏，成本可以忽略。
     */
    private List<Document> mergeKeywordHits(String query, List<Document> vectorHits, int topK) {
        List<String> terms = DOMAIN_TERMS.stream().filter(query::contains).toList();
        if (terms.isEmpty()) {
            return vectorHits;
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        vectorHits.forEach(d -> seen.add(d.getText()));

        List<Document> merged = new java.util.ArrayList<>(vectorHits);
        for (String term : terms) {
            List<AiKnowledgeDocPO> rows = docMapper.selectList(Wrappers.<AiKnowledgeDocPO>lambdaQuery()
                    .eq(AiKnowledgeDocPO::getStatus, 1)
                    .like(AiKnowledgeDocPO::getContent, term)
                    .last("limit 2"));
            for (AiKnowledgeDocPO d : rows) {
                if (seen.add(d.getContent())) {
                    merged.add(new Document(d.getContent(),
                            Map.of("title", d.getTitle(), "category", d.getCategory())));
                }
            }
        }
        return merged.size() <= topK + 1 ? merged : merged.subList(0, topK + 1);
    }

    /** 判断是否配置了真实 key：环境变量、application-local.yml、配置文件三处任意一处生效即可 */
    public boolean isAiConfigured() {
        if (apiKey == null || apiKey.isBlank()) {
            return false;
        }
        String k = apiKey.trim();
        return !k.startsWith("demo") && !k.startsWith("${");
    }
}
