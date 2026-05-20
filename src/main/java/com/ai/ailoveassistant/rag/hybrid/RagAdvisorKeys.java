package com.ai.ailoveassistant.rag.hybrid;

/**
 * Advisor 链里传递检索结果的 context 键名（类似 Map 的 key）。
 * <p>
 * <b>数据流（混合模式）</b>
 * <pre>
 *   HybridKnowledgeAdvisor.before()
 *        │
 *        ├─ put(LOCAL_DOCUMENTS,  本地 Document 列表)
 *        ├─ put(CLOUD_DOCUMENTS,   云 Document 列表)
 *        └─ put(RETRIEVED_DOCUMENTS, 上面两个列表合并)
 *        │
 *        ▼
 *   RagRetrievalLoggingAdvisor.before() 只读上述 key 打日志
 *        │
 *        ▼
 *   大模型（Prompt 里已是拼好的长 user 消息，不直接读这些 key）
 * </pre>
 * <p>
 * 仅本地模式不使用本类的 key，而使用 Spring 自带的
 * {@link org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor#RETRIEVED_DOCUMENTS}。
 */
public final class RagAdvisorKeys {

    /** 本地 + 云全部切片，用于日志里打印「总命中 N 条」 */
    public static final String RETRIEVED_DOCUMENTS = "rag_retrieved_documents";

    /** 仅 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor#retrieveLocal} 的返回值 */
    public static final String LOCAL_DOCUMENTS = "rag_local_documents";

    /** 仅 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor#retrieveCloud} 的返回值 */
    public static final String CLOUD_DOCUMENTS = "rag_cloud_documents";

    private RagAdvisorKeys() {
    }
}
