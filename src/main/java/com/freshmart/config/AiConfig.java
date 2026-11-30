package com.freshmart.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * AI 装配：
 * <ul>
 *   <li>ChatClient：对话入口，由 Spring AI 自动配置的 Builder 构建</li>
 *   <li>SimpleVectorStore：内存向量库，启动时从 ai_knowledge_doc 灌入</li>
 * </ul>
 * 用内存版向量库的原因：知识库只有几十条，上 Milvus/pgvector 属于过度设计，
 * 重启重建索引的成本远低于运维成本。
 */
@Configuration
public class AiConfig {

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }

    @Bean
    public SimpleVectorStore vectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }
}
