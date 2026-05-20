# 云 RAG（阿里云百炼）— 架构与面试速记

> 包路径：`com.ai.ailoveassistant.rag.cloud`  
> 数据源：百炼控制台知识库（`cloud-document/*.md` 上传）  
> 相关：[本地 RAG](./rag-local.md) · [混合检索](./rag-local.md#7-与云-rag--混合模式)

---

## 1. 解决什么问题？

**本地三篇 FAQ 覆盖有限**；云库放沟通、异地恋、分手疗愈等扩展文档。应用在对话时通过 **百炼 Retrieve API** 拉取云库切片，与本地结果合并后回答。

**分工**：本地 = 自建 pgvector + 自控索引；云 = 百炼托管切片 / 向量 / Rerank，应用只调检索 API。

---

## 2. 架构（一图看懂）

```mermaid
flowchart LR
  subgraph 云端_控制台完成
    UP[上传 cloud-document/*.md]
    BL[百炼：解析 / 切片 / embedding-v4]
    IDX[(云知识库 Index)]
    UP --> BL --> IDX
  end

  subgraph 应用侧
    U[用户问题] --> DR[DashScopeDocumentRetriever]
    DR -->|Retrieve API| IDX
    DR --> ADV[DocumentRetrievalAdvisor 或 Hybrid]
    ADV --> LLM[通义千问]
  end
```

**注意**：云库 **不在** 本机 `vector_store` 表里；计费是知识库实例时长 + 检索 Token（见百炼计费文档）。

---

## 3. 两条链路（应用视角）

| 链路 | 谁做 | 本项目 |
|------|------|--------|
| **建库 / 索引** | 百炼控制台 + 连接器 | 人工上传 md，解析完成后即可 |
| **检索（读）** | `DashScopeDocumentRetriever` | 对话或 `GET /rag/cloud/retrieve` |

```text
用户问题 → DashScopeDocumentRetriever.retrieve(Query)
         → 百炼：向量 TopK + 关键词 + qwen3-rerank（问答模式）
         → 返回 Document 列表 → 注入 Prompt
```

---

## 4. 核心类

| 类 | 职责 |
|----|------|
| `CloudRagProperties` | `app.rag.cloud.*`：indexId、workspaceId、rerank 等 |
| `CloudRagConfig` | 创建 `DashScopeDocumentRetriever`；非混合时注册 `DocumentRetrievalAdvisor` |
| `CloudRagController` | `/rag/cloud/status`、`/rag/cloud/retrieve` 联调 |
| `HybridKnowledgeAdvisor`（`rag.hybrid`） | 本地 + 云并行检索，合并进一条用户 Prompt |

依赖：`spring-ai-alibaba-starter-dashscope`（内含 `DashScopeDocumentRetriever`、`DocumentRetrievalAdvisor`）。

---

## 5. 技术亮点（面试可讲）

1. **双库互补，而非二选一**  
   本地控核心 FAQ 与数据主权；云库快速扩文档、用百炼 Rerank，适合 PoC 与运营更新。

2. **官方 Retriever，少写 HTTP 签名**  
   `DashScopeDocumentRetriever` 封装 Retrieve API，与 DashScope API Key 复用。

3. **混合 Advisor 自定义合并**  
   `HybridKnowledgeAdvisor` 同时调 pgvector 与百炼，分区标注【本地】【云】，避免双 Advisor 重复注入。

4. **条件装配**  
   `app.rag.cloud.enabled=false` 时不创建 Retriever Bean，本地单机开发无云库也能跑。

5. **云侧能力下沉**  
   多轮改写、Rerank、混合检索在百炼完成；应用只关心「问题 → 文档列表」。

---

## 6. 关键配置

```bash
export BAILIAN_RAG_ENABLED=true
export BAILIAN_INDEX_ID=知识库ID          # 控制台详情，优先于名称
export BAILIAN_WORKSPACE_ID=llm-xxxx     # 子业务空间必填
export DASHSCOPE_API_KEY=sk-xxxx
```

```yaml
app.rag.cloud:
  enabled: ${BAILIAN_RAG_ENABLED:false}
  index-id: ${BAILIAN_INDEX_ID:}
  workspace-id: ${BAILIAN_WORKSPACE_ID:}
  rerank-top-n: 5
  rerank-min-score: 0.2

app.rag.hybrid:
  enabled: true    # local + cloud 都开时，走 HybridKnowledgeAdvisor
```

---

## 7. LoveApp 三种 RAG 模式

| local | cloud | hybrid | 行为 |
|:-----:|:-----:|:------:|------|
| ✓ | ✗ | - | 仅 `QuestionAnswerAdvisor` |
| ✗ | ✓ | - | 仅 `DocumentRetrievalAdvisor` |
| ✓ | ✓ | ✓ | `HybridKnowledgeAdvisor` 合并双库 |

Advisor 顺序（before，数字小先执行）：Logger(0) → Re2(10) → Memory(15) → **Hybrid(49)** → 日志(55) → History(100)。

---

## 8. 本地 embedding 与云 embedding

| | 本地 | 云（百炼控制台） |
|--|------|------------------|
| 模型 | text-embedding-v3 | text-embedding-v4（常见） |
| 存储 | PostgreSQL pgvector | 百炼平台存储 |
| 能否混用同一向量表 | **不能** | 各自检索、各自索引 |

面试话术：两套索引独立，查询时各用各的模型；只在 **Prompt 层** 合并文本，不做向量空间合并。

---

## 9. 面试题精选

**Q1：为什么做云 + 本地双库？**  
本地：可控、无云库规格费、适合核心 FAQ；云：扩容快、带 Rerank。双库覆盖更多场景。

**Q2：云库索引需要写代码吗？**  
不需要。控制台上传文档、配置切片与模型；应用只调 Retrieve。本地才用 `KnowledgeIndexService` 写 pgvector。

**Q3：`DashScopeDocumentRetriever` 和 `QuestionAnswerAdvisor` 区别？**  
前者查 **百炼远程** 知识库；后者查 **本地 VectorStore**。混合时用自定义 Advisor 调两者。

**Q4：混合模式如何避免检索两次注入冲突？**  
不用两个 RAG Advisor 叠加以避免重复模板；一个 `HybridKnowledgeAdvisor` 合并上下文，一次改写用户 Prompt。

**Q5：百炼知识库一直开着是否一直扣费？**  
**知识库实例**按小时计规格费（标准版约 0.03 元/库/小时）；删库才停。检索另计 Token 费。

**Q6：Retrieve 里 Rerank 是干什么的？**  
粗召回后再用排序模型（如 qwen3-rerank）按问答相关度重排，提高 Top 片段质量；比纯向量分数更贴 FAQ。

**Q7：子账号访问云库失败？**  
需 RAM 权限 + 加入业务空间；`workspace-id` 配错会 Index NotExist。

**Q8：云库更新了文档，应用要重启吗？**  
一般不用。百炼侧索引更新后，下次 `retrieve` 即新数据；应用只配 indexId。

---

## 10. 排障速查

| 现象 | 先看 |
|------|------|
| Bean 未创建 | `BAILIAN_RAG_ENABLED=true` 且 index-id/name 已配 |
| Index NotExist | workspace-id、indexId 是否与控制台一致 |
| 检索空 | 控制台「命中测试」；文档是否「解析完成」 |
| 混合只有本地 | 云 Bean 是否加载；日志是否「百炼云 RAG 检索失败」 |

**联调接口**：`GET /api/rag/cloud/retrieve?query=异地恋如何维持信任`

---

## 11. 文档素材

| 目录 | 用途 |
|------|------|
| `resources/document/` | 本地索引（3 篇） |
| `resources/cloud-document/` | 上传百炼（6 篇 + 可选 README） |

控制台建议：智能切分 ~600 字、`text-embedding-v4`、`qwen3-rerank` 问答模式、最终召回 5 条。
