# RAG 知识库总览

本项目采用 **本地 pgvector + 阿里云百炼云知识库** 双 RAG，对话时可混合检索。

| 文档 | 内容 |
|------|------|
| **[本地 RAG（pgvector）](./rag-local.md)** | 索引幂等、pgvector、QuestionAnswerAdvisor、面试题 |
| **[云 RAG（百炼）](./rag-cloud.md)** | DashScopeDocumentRetriever、混合模式、计费与面试题 |

**混合模式**：`app.rag.local.enabled` + `app.rag.cloud.enabled` + `app.rag.hybrid.enabled=true` → `HybridKnowledgeAdvisor` 合并双库结果。

**与对话记忆**：RAG 是全局 FAQ；记忆按 `chatId` 存多轮对话。详见 [chat-memory.md](./chat-memory.md)。

**包结构**：

```text
rag.local/   → 切片、索引、本地检索
rag.cloud/   → 百炼检索
rag.hybrid/  → 双库合并 + 命中日志
```

**代码 Review 顺序** → [rag-code-review.md](./rag-code-review.md)
