# RAG 代码 Review 顺序

按「先建立全局 → 再索引写入 → 再检索读出 → 最后装配与运维」阅读，每步对照 [rag-local.md](./rag-local.md) / [rag-cloud.md](./rag-cloud.md)。

| 顺序 | 文件 | 关注点 |
|:----:|------|--------|
| 1 | `rag/RagBootstrapConfiguration.java` | 三类 `@ConfigurationProperties` 是否都绑定 |
| 2 | `rag/local/LocalRagProperties.java` | topK、threshold、markdown 路径 |
| 3 | `rag/cloud/CloudRagProperties.java` | indexId / workspaceId |
| 4 | `rag/hybrid/HybridRagProperties.java` | hybrid 开关与 Prompt 模板占位符 |
| 5 | `rag/local/LocalDocumentLoader.java` | 切片规则（`####` 标题）与 loader 职责边界 |
| 6 | `rag/local/index/RagIndexKeyUtil.java` | indexKey、checksum、确定性 vectorId |
| 7 | `rag/local/index/RagIndexRecordEntity.java` | 台账字段含义 |
| 8 | `rag/local/index/RagSourceFileEntity.java` | 文件级 checksum |
| 9 | `rag/local/index/KnowledgeIndexService.java` | **核心**：幂等、变更、批量写入 |
| 10 | `rag/local/index/KnowledgeIndexStartupRunner.java` | 启动索引与 failOnIndexError |
| 11 | `rag/local/LocalRagConfig.java` | QA Advisor 与 hybrid 互斥条件 |
| 12 | `rag/cloud/CloudRagConfig.java` | Retriever Bean、仅云模式 DocumentRetrievalAdvisor |
| 13 | `rag/hybrid/HybridKnowledgeAdvisor.java` | **核心**：双库检索、Prompt 改写、Re2 原文 |
| 14 | `rag/hybrid/RagAdvisorKeys.java` | context 键约定 |
| 15 | `rag/hybrid/RagRetrievalLoggingAdvisor.java` | order=55、before/after 分工 |
| 16 | `app/LoveApp.java` | 三种 RAG 模式分支与 Advisor 插入位置 |
| 17 | `controller/LocalRagController.java` | 运维 status / index |
| 18 | `controller/CloudRagController.java` | 云检索联调 |
| 19 | `application.yaml` → `app.rag.*` | 与环境变量一致性 |
| 20 | 测试 `KnowledgeIndexServiceTest`、`LoveAppRagChatTest` | 索引与 E2E 对话 |

**Review 检查清单（每项过一遍）**

- [ ] 本地：文件未变更时是否跳过 embedding
- [ ] 本地：文件变更是否先删旧向量再写新切片
- [ ] 混合：是否避免 QA + DocumentRetrieval + Hybrid 三个同时生效
- [ ] 混合：检索用的是 Re2 原文还是改写后 Prompt
- [ ] 云：enabled=true 时 indexId/name 缺失是否快速失败
- [ ] 云：单库失败是否降级（混合模式下 warn 后返回空列表）
- [ ] Advisor order：Hybrid(49) < Logging(55) < History(100)
- [ ] RAG 与 chat_memory / chat_history 表无混写
