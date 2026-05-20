/**
 * <b>云 RAG 包</b>：对接阿里云百炼「知识库 Retrieve API」，不负责建索引。
 * <p>
 * <b>和本地包的分工</b>
 * <table border="1">
 *   <tr><th></th><th>本地 rag.local</th><th>本包 rag.cloud</th></tr>
 *   <tr><td>文档放哪</td><td>classpath/document/*.md</td><td>百炼控制台上传</td></tr>
 *   <tr><td>谁做 embedding</td><td>应用启动时 KnowledgeIndexService</td><td>百炼控制台建库时</td></tr>
 *   <tr><td>谁做检索</td><td>VectorStore.similaritySearch</td><td>DashScopeDocumentRetriever</td></tr>
 *   <tr><td>向量存哪</td><td>PostgreSQL vector_store</td><td>百炼平台</td></tr>
 * </table>
 * <p>
 * <b>本包只产出 2 类 Spring Bean（见 {@link com.ai.ailoveassistant.rag.cloud.CloudRagConfig}）</b>
 * <ol>
 *   <li>{@code DocumentRetriever bailianDocumentRetriever} — 只要 cloud.enabled=true 就有</li>
 *   <li>{@code DocumentRetrievalAdvisor cloudDocumentRetrievalAdvisor} — 仅「只开云、不开混合」时才有</li>
 * </ol>
 * <p>
 * <b>三种运行模式（由 LoveApp + 条件注解共同决定）</b>
 * <pre>
 * 模式 A 仅云：local=false, cloud=true
 *   → CloudRagConfig 注册 DocumentRetrievalAdvisor，对话时自动检索云库
 *
 * 模式 B 混合：local=true, cloud=true, hybrid=true（默认）
 *   → 只有 bailianDocumentRetriever；检索在 hybrid.HybridKnowledgeAdvisor 里手动调用
 *   → 不再注册 DocumentRetrievalAdvisor（避免和 Hybrid 重复改 Prompt）
 *
 * 模式 C 仅本地：cloud=false
 *   → 本包整个 Configuration 不加载（@ConditionalOnProperty cloud.enabled）
 * </pre>
 */
package com.ai.ailoveassistant.rag.cloud;
