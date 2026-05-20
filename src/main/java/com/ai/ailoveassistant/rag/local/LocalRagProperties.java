package com.ai.ailoveassistant.rag.local;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 本地 RAG（pgvector）配置，绑定 {@code app.rag.local.*}。
 * 详见 {@code docs/rag-local.md}。
 */
@Data
@ConfigurationProperties(prefix = "app.rag.local")
public class LocalRagProperties {

    /** 是否启用本地检索与索引组件 */
    private boolean enabled = true;

    /** 启动时执行 {@link com.ai.ailoveassistant.rag.local.index.KnowledgeIndexStartupRunner} */
    private boolean indexOnStartup = true;

    /** true：TRUNCATE vector_store 并清空台账后全量重建（开发用） */
    private boolean forceReindex = false;

    /** Spring Resource pattern，默认 classpath 下三篇 FAQ */
    private String markdownLocation = "classpath:document/*.md";

    /** similaritySearch 返回条数上限 */
    private int topK = 4;

    /** 低于此相似度的切片不注入 Prompt（混合模式下同样生效） */
    private double similarityThreshold = 0.5;

    /** 仅本地模式 QuestionAnswerAdvisor 的 order；混合模式用 app.rag.hybrid.advisor-order */
    private int advisorOrder = 50;

    /** 索引异常时是否 fail-fast 终止应用启动 */
    private boolean failOnIndexError = false;

    /** 单次 vectorStore.add 的 Document 条数，过大易触发 embedding API 超时 */
    private int indexBatchSize = 32;
}
