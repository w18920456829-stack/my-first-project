package com.ai.ailoveassistant.rag.cloud;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 绑定 {@code app.rag.cloud.*}，控制百炼云知识库相关 Bean 是否创建、连哪个库。
 * <p>
 * <b>注意</b>：workspaceId 请通过 {@code spring.ai.dashscope.workspace-id} 配置（见 application.yaml）；
 * rerankTopN / rerankMinScore / enableReranking 会传入 {@code DashScopeDocumentRetrieverOptions}。
 */
@Data
@ConfigurationProperties(prefix = "app.rag.cloud")
public class CloudRagProperties {

    /**
     * 总开关。false 时整个 {@link CloudRagConfig} 不加载，如同未接入云库。
     * 环境变量常用：{@code BAILIAN_RAG_ENABLED=true}。
     */
    private boolean enabled = false;

    /**
     * 百炼控制台 → 知识库详情里的 ID（推荐）。
     * 与 indexName 二选一；都配时优先 indexId。
     */
    private String indexId;

    /**
     * 知识库显示名称。未配 indexId 时使用。
     */
    private String indexName;

    /**
     * 业务空间 ID（形如 llm-xxxx）。
     * 知识库建在子空间时必须配置，否则 Retrieve 找不到 Index。
     */
    private String workspaceId;

    /** 预留，未接入 Retriever 参数 */
    private int rerankTopN = 5;

    /** 预留，未接入 Retriever 参数 */
    private float rerankMinScore = 0.2f;

    /** 预留，未接入 Retriever 参数 */
    private boolean enableReranking = true;

    /**
     * 仅「单云模式」下 DocumentRetrievalAdvisor 在 Advisor 链中的顺序。
     * 混合模式不走该 Advisor，此项不生效。
     */
    private int advisorOrder = 48;

    /**
     * 仅「单云模式」使用的 Prompt 片段模板。
     * <p>
     * 占位符 {@code {question_answer_context}} 由 DocumentRetrievalAdvisor 填入检索到的 FAQ 正文。
     * 混合模式改用 {@code app.rag.hybrid.context-prompt-template}（含 local_context / cloud_context）。
     */
    private String contextPromptTemplate = """
            以下是与用户问题相关的恋爱知识库参考（来自阿里云百炼云知识库，请优先依据这些内容回答，不足处再结合专业常识）。
            ---------------------
            {question_answer_context}
            ---------------------
            """;
}
