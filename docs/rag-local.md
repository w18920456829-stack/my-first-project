# 本地 RAG（pgvector）— 架构与面试速记

> 包路径：`com.ai.ailoveassistant.rag.local`  
> 数据源：`src/main/resources/document/*.md`（单身 / 恋爱 / 已婚三篇 FAQ）  
> 相关：[云 RAG](./rag-cloud.md) · [对话记忆](./chat-memory.md)

---

## 1. 解决什么问题？

用户问 FAQ 类问题（如「单身如何扩大社交圈」）时，**先从本地向量库检索相关切片**，再交给大模型生成——回答更贴项目文档，而不是纯靠模型「瞎编」。

---

## 2. 架构（一图看懂）

```mermaid
flowchart LR
  subgraph 写入_启动或手动
    MD[document/*.md]
    L[LocalDocumentLoader 切片]
    I[KnowledgeIndexService]
    E[DashScope embedding-v3]
    VS[(vector_store)]
    M[(rag_index_record)]
    MD --> L --> I --> E --> VS
    I --> M
  end

  subgraph 读取_对话时
    U[用户问题] --> QA[QuestionAnswerAdvisor]
    QA -->|similaritySearch| VS
    QA --> LLM[通义千问]
  end
```

**边界**：本地 RAG 存的是 **产品 FAQ**，不是用户聊天记录（记忆见 `chat_memory_message`）。

---

## 3. 两条链路

| 链路 | 入口 | 做了什么 |
|------|------|----------|
| **索引（写）** | `KnowledgeIndexStartupRunner` / `POST /rag/local/index` | 扫 md → 按 `####` 切片 → embedding → 写 pgvector + 台账 |
| **检索（读）** | `LoveApp.doChat` → `QuestionAnswerAdvisor` | 用问题向量检索 TopK → 注入 Prompt → 调模型 |

```text
索引：md → MarkdownDocumentReader → indexKey + vectorId → vectorStore.add() → 台账幂等跳过
检索：用户问题 → similaritySearch(topK, threshold) → 命中片段进 Prompt
```

---

## 4. 核心类（背这个表就够）

| 类 | 职责 |
|----|------|
| `LocalRagProperties` | `app.rag.local.*` 配置 |
| `LocalDocumentLoader` | 只负责加载 + 切片，**不向量化** |
| `KnowledgeIndexService` | 索引编排：checksum、幂等、批量写入 |
| `RagIndexKeyUtil` | 切片业务键 + 确定性 UUID（向量主键） |
| `RagIndexRecordEntity` / `RagSourceFileEntity` | 台账：哪些文件、哪些切片已入库 |
| `LocalRagConfig` | 注册 `QuestionAnswerAdvisor`（非混合模式时） |
| `LocalRagController` | `/rag/local/status`、`/rag/local/index` 运维 |

---

## 5. 技术亮点（面试可讲）

1. **索引与检索分离**  
   写入走 `KnowledgeIndexService`，读取走 `QuestionAnswerAdvisor`，职责清晰、易测。

2. **启动幂等 + 变更感知**  
   `rag_source_file` 存文件 checksum；未改文件跳过 re-embedding，省钱省时间。

3. **持久化 pgvector，非内存向量库**  
   重启不丢索引；与 JPA 业务表同库，运维简单。

4. **确定性 vectorId**  
   `indexKey → UUID`，同一内容重复索引不会产生重复向量行。

5. **Advisor 链集成**  
   与 Re2、Memory、History 共存；RAG 只改 Prompt，不碰落库逻辑。

---

## 6. 关键配置

```yaml
app.rag.local:
  enabled: true
  markdown-location: classpath:document/*.md
  top-k: 4
  similarity-threshold: 0.5
  index-on-startup: true
  force-reindex: false   # true 会 TRUNCATE vector_store，慎用

spring.ai:
  dashscope.embedding.options.model: text-embedding-v3
  vectorstore.pgvector:
    index-type: HNSW
    distance-type: COSINE_DISTANCE
```

---

## 7. 与云 RAG / 混合模式

| 模式 | 本地检索组件 |
|------|----------------|
| 仅本地 | `QuestionAnswerAdvisor` |
| 本地 + 云 + `hybrid.enabled=true` | `HybridKnowledgeAdvisor` 内 `vectorStore.similaritySearch()`，**不再**单独注册 QA |

---

## 8. 面试题精选

**Q1：什么是 RAG？你们怎么做的？**  
先检索知识库片段，再生成。我们是 Naive RAG：FAQ 切片向量化进 pgvector，对话时 `QuestionAnswerAdvisor` 做相似度检索后注入 Prompt。

**Q2：为什么不用内存向量库？**  
要持久化、可运维、与 PostgreSQL 统一；重启、扩缩容不丢索引。

**Q3：索引和检索为什么拆两个类？**  
写入重、读频繁；拆分后索引可异步/手动触发，检索只在 Advisor 里，符合单一职责。

**Q4：如何保证启动不重复 embedding？**  
`rag_index_record` 记已入库的 `indexKey`；`rag_source_file` 记文件 checksum，文件未变整文件跳过。

**Q5：向量维度不对会怎样？**  
`vector(n)` 的 n 必须与 embedding 模型输出一致，否则插入/检索报错；换模型需重建向量表。

**Q6：RAG 和对话记忆有什么区别？**  
记忆是用户多轮对话（按 chatId）；RAG 是全局 FAQ（按问题相似度）。表、写入时机、读取方式都不同。

**Q7：`similarity-threshold` 有什么用？**  
低于阈值的切片不注入 Prompt，减少噪声；太高可能「未命中」，需结合日志调参。

**Q8：`force-reindex` 做什么？**  
清空 `vector_store` 和台账后全量重建；仅开发或大版本换模时用。

---

## 9. 排障速查

| 现象 | 先看 |
|------|------|
| 回答很泛 | 日志是否「未命中」；降 threshold 或检查是否已 `/rag/local/index` |
| 启动报 pgvector | 库中执行 `CREATE EXTENSION vector` |
| 改了 md 没生效 | checksum 应触发重索引；或临时 `force-reindex: true` |

---

## 10. 延伸阅读

- 实现代码：`rag/local/`
- 测试：`KnowledgeIndexServiceTest`、`LoveAppRagChatTest`
