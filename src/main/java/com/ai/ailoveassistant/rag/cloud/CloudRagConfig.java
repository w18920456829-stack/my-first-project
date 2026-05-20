package com.ai.ailoveassistant.rag.cloud;

import com.alibaba.cloud.ai.advisor.DocumentRetrievalAdvisor;
import com.alibaba.cloud.ai.dashscope.api.DashScopeApi;
import com.alibaba.cloud.ai.dashscope.rag.DashScopeDocumentRetriever;
import com.alibaba.cloud.ai.dashscope.rag.DashScopeDocumentRetrieverOptions;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * 百炼云 RAG 的 Spring 装配类。
 * <p>
 * <b>本类不处理「上传文档、切片、embedding」</b>——那些都在百炼控制台完成。
 * 本类只做一件事：在 Java 里创建「能调用百炼 Retrieve 接口」的客户端 Bean。
 * <p>
 * <b>加载前提（两个注解同时满足才会执行本 Configuration）</b>
 * <ul>
 *   <li>{@link ConditionalOnClass}：classpath 里有 DashScopeDocumentRetriever（由 starter-dashscope 提供）</li>
 *   <li>{@link ConditionalOnProperty}：application.yaml 里 {@code app.rag.cloud.enabled=true}</li>
 * </ul>
 */
@Slf4j
@Configuration
@ConditionalOnClass(DashScopeDocumentRetriever.class)
@ConditionalOnProperty(prefix = "app.rag.cloud", name = "enabled", havingValue = "true")
public class CloudRagConfig {

    /**
     * 百炼知识库检索客户端（核心 Bean）。
     * <p>
     * <b>谁会用这个 Bean？</b>
     * <ul>
     *   <li>混合模式：{@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor#retrieveCloud} 注入调用</li>
     *   <li>仅云模式：交给 {@link DocumentRetrievalAdvisor}，在每次对话 before 里自动 retrieve</li>
     *   <li>联调：{@link com.ai.ailoveassistant.controller.CloudRagController#retrieve} 手动测检索</li>
     * </ul>
     * <p>
     * <b>一次 retrieve 在百炼侧发生了什么（简化）</b>
     * <pre>
     *   你的 query 文本
     *     → 百炼把 query 向量化
     *     → 在指定知识库 Index 里做向量检索 + 关键词检索
     *     → 可选 Rerank 重排（控制台里配的 qwen3-rerank）
     *     → 返回 TopN 条 Document（text + metadata）
     * </pre>
     */
    @Bean
    DocumentRetriever bailianDocumentRetriever(DashScopeApi dashScopeApi, CloudRagProperties properties) {
        // 没配 indexId/indexName 时立刻失败，避免运行时才 404
        validateCloudConfig(properties);

        // 百炼 SDK 暴露的方法叫 withIndexName，但实际可填「知识库 ID」或「知识库名称」
        String indexKey = StringUtils.hasText(properties.getIndexId())
                ? properties.getIndexId()
                : properties.getIndexName();

        DashScopeDocumentRetrieverOptions.Builder optionsBuilder = DashScopeDocumentRetrieverOptions.builder()
                .withIndexName(indexKey)
                .withEnableReranking(properties.isEnableReranking())
                .withRerankTopN(properties.getRerankTopN())
                .withRerankMinScore(properties.getRerankMinScore());

        // workspaceId 在 1.1.2.x 已移至 DashScopeApi（spring.ai.dashscope.workspace-id），不再在 RetrieverOptions 上配置
        if (StringUtils.hasText(properties.getWorkspaceId())) {
            log.warn("app.rag.cloud.workspace-id 已配置，请同步设置 spring.ai.dashscope.workspace-id={}，否则可能 Index NotExist",
                    properties.getWorkspaceId());
        }

        log.info("百炼云知识库检索已启用 indexId={}, indexName={}, rerankTopN={}",
                properties.getIndexId(), properties.getIndexName(), properties.getRerankTopN());

        // DashScopeApi 与 Chat 共用同一个 API Key（spring.ai.dashscope.api-key）
        return new DashScopeDocumentRetriever(dashScopeApi, optionsBuilder.build());
    }

    /**
     * 「仅云、不混合」模式下的对话 Advisor。
     * <p>
     * <b>条件解读（非常重要）</b>：
     * <pre>
     *   @ConditionalOnProperty(hybrid.enabled = false, matchIfMissing = true)
     *
     *   hybrid.enabled 缺失时视为 true  → 本 Bean 默认【不】创建
     *   hybrid.enabled = true          → 不创建（混合模式用 HybridKnowledgeAdvisor 代替）
     *   hybrid.enabled = false         → 创建（仅云模式，由它自动把云库片段塞进 Prompt）
     * </pre>
     * <p>
     * <b>DocumentRetrievalAdvisor 内部逻辑（概念上）</b>：在 ChatClient 调用模型前，
     * 用用户问题调用上面的 bailianDocumentRetriever，把返回的 Document 填进
     * {@code {question_answer_context}} 模板，再交给大模型。
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.rag.hybrid", name = "enabled", havingValue = "false", matchIfMissing = true)
    DocumentRetrievalAdvisor cloudDocumentRetrievalAdvisor(DocumentRetriever bailianDocumentRetriever,
                                                         CloudRagProperties properties) {
        PromptTemplate promptTemplate = new PromptTemplate(properties.getContextPromptTemplate());
        return new DocumentRetrievalAdvisor(bailianDocumentRetriever, promptTemplate, properties.getAdvisorOrder());
    }

    private static void validateCloudConfig(CloudRagProperties properties) {
        if (!StringUtils.hasText(properties.getIndexId()) && !StringUtils.hasText(properties.getIndexName())) {
            throw new IllegalStateException(
                    "app.rag.cloud.enabled=true 时必须配置 app.rag.cloud.index-id 或 app.rag.cloud.index-name");
        }
    }
}
