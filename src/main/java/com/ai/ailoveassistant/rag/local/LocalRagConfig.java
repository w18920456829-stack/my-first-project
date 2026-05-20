package com.ai.ailoveassistant.rag.local;

import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 本地 RAG 检索 Bean：{@link QuestionAnswerAdvisor} 封装「similaritySearch + Prompt 注入」。
 */
@Configuration
public class LocalRagConfig {

    /**
     * 注册条件（同时满足）：
     * <ol>
     *   <li>app.rag.local.enabled=true</li>
     *   <li>以下任一：未开云库 / hybrid.enabled=false（即非双库混合模式）</li>
     * </ol>
     * 双库混合时由 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor} 自行调用 VectorStore，
     * 若再注册本 Bean 会导致同一次对话检索两次本地库。
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.rag.local", name = "enabled", havingValue = "true", matchIfMissing = true)
    @ConditionalOnExpression("${app.rag.cloud.enabled:false} == false || ${app.rag.hybrid.enabled:true} == false")
    QuestionAnswerAdvisor localQuestionAnswerAdvisor(VectorStore vectorStore, LocalRagProperties properties) {
        SearchRequest searchRequest = SearchRequest.builder()
                .topK(properties.getTopK())
                .similarityThreshold(properties.getSimilarityThreshold())
                .build();

        return QuestionAnswerAdvisor.builder(vectorStore)
                .searchRequest(searchRequest)
                .order(properties.getAdvisorOrder())
                .build();
    }
}
