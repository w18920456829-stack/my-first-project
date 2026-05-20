package com.ai.ailoveassistant.rag.hybrid;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 混合模式专用配置 {@code app.rag.hybrid.*}。
 * <p>
 * <b>生效条件</b>：仅当 LoveApp 判定 {@code local && cloud && hybrid.enabled} 时，
 * 才会注册 {@link HybridKnowledgeAdvisor}；此时本地 {@code QuestionAnswerAdvisor}
 * 和云的 {@code DocumentRetrievalAdvisor} 都<b>不会</b>注册（见各自 Config 上的条件注解）。
 */
@Data
@ConfigurationProperties(prefix = "app.rag.hybrid")
public class HybridRagProperties {

    /**
     * true（默认）：双库时用 HybridKnowledgeAdvisor 合并检索。
     * false：若 local、cloud 都开，会退化成两个独立 RAG Advisor 各改一次 Prompt（不推荐）。
     */
    private boolean enabled = true;

    /**
     * HybridKnowledgeAdvisor 的 order，默认 49。
     * 见 {@link HybridKnowledgeAdvisor#getOrder()} 注释。
     */
    private int advisorOrder = 49;

    /**
     * 合并后「用户消息」的全文模板。
     * <ul>
     *   <li>{@code {local_context}} — pgvector 检索结果，无命中时显示占位文案</li>
     *   <li>{@code {cloud_context}} — 百炼检索结果</li>
     *   <li>{@code {query}} — 用户原问题（与 Re2 无关的短句）</li>
     * </ul>
     */
    private String contextPromptTemplate = """
            以下是与用户问题相关的恋爱知识库参考（请优先依据这些内容回答，不足处再结合专业常识）：

            【本地知识库】
            {local_context}

            【云知识库（百炼）】
            {cloud_context}

            用户问题：{query}
            """;
}
