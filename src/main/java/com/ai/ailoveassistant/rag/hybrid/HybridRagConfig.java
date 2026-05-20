package com.ai.ailoveassistant.rag.hybrid;

import org.springframework.context.annotation.Configuration;

/**
 * 混合 RAG 包占位配置类。
 * <p>
 * 当前混合逻辑全部在 {@link HybridKnowledgeAdvisor}（@Component 自动注册），
 * 配置项在 {@link HybridRagProperties}（由 {@link com.ai.ailoveassistant.rag.RagBootstrapConfiguration} 启用）。
 * 保留空 Configuration 便于以后在此注册额外 Bean（例如自定义合并策略）。
 */
@Configuration
public class HybridRagConfig {
}
