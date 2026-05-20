# 对话记忆与聊天历史 — 架构与实现说明

本文档说明 `ai-love-assistant` 中 **多轮对话记忆**、**全量聊天历史** 与 **Advisor 链** 的整体设计，便于阅读代码、排查问题或准备面试。

FAQ 知识库 RAG 见 [rag-knowledge.md](./rag-knowledge.md)（[本地](./rag-local.md) · [云](./rag-cloud.md)）。

---

## 1. 要解决什么问题？

> **链路顺序速查**：运行时 `doChat` 见 [§3.1～3.3](#31-运行时总览时序)；查历史 API 见 [§3.4](#34-查询历史链路http--db)；读源码顺序见 [§3.5](#35-读代码时的类顺序与链路对应)。

| 需求 | 做法 |
|------|------|
| 模型「记得」之前聊过什么 | 滑动窗口记忆 → 拼进 Prompt |
| 重启后不丢对话 | `ChatMemoryRepository` 持久化（内存 / 文件 / DB） |
| 用户/运营查看完整聊天记录 | 全量历史表 `chat_message_history`，只增不删 |
| 控制 Token 与成本 | `max-messages` 限制窗口条数 |
| 提升推理类问题效果（可选） | `ReReadingAdvisor` 在发给模型前改写 Prompt |

核心思想：**给模型看的上下文** 与 **给用户查的完整历史** 是两条轨道，不要混在一张表里硬扛。

---

## 2. 系统架构（鸟瞰）

```mermaid
flowchart TB
    subgraph 入口
        LA[LoveApp.doChat / doChatWithReport]
        API[ChatHistoryController]
    end

    subgraph ChatClient_Advisor链
        L[MyLoggerAdvisor order=0]
        R[ReReadingAdvisor order=10]
        M[MessageChatMemoryAdvisor]
        H[ChatHistoryAdvisor order=100]
        CM[ChatModel 通义千问]
    end

    subgraph 轨道A_滑动窗口
        WIN[MessageWindowChatMemory]
        REPO[(ChatMemoryRepository)]
        T1[(chat_memory_message)]
    end

    subgraph 轨道B_全量历史
        SVC[ChatHistoryService]
        T2[(chat_message_history)]
    end

    LA -->|CONVERSATION_ID=chatId| L
    L --> R --> M --> H --> CM
    M --> WIN --> REPO --> T1
    H -->|append 原文+回复| SVC --> T2
    API --> SVC
```

### 2.1 两条数据轨道对比

| 维度 | 轨道 A：窗口记忆 | 轨道 B：全量历史 |
|------|------------------|------------------|
| 表名 | `chat_memory_message` | `chat_message_history` |
| 谁写入 | `MessageChatMemoryAdvisor` + `MessageWindowChatMemory` | `ChatHistoryAdvisor` + `ChatHistoryService` |
| 写入策略 | `saveAll`：**先删后插**，只保留窗口内 N 条 | **只 INSERT**，不删旧行 |
| 条数上限 | `app.chat-memory.max-messages`（默认 10） | 无上限（查询可 `limit`） |
| 用途 | 组装发给模型的 Prompt | HTTP 查询、审计、展示 |
| 用户消息存什么 | 当前为 **Re2 改写后的文本**（见 §5.3） | **用户原文**（从 context 读取） |

---

## 3. 链路顺序（运行时 + 读代码）

以 `loveApp.doChat("user-001", "我很难过")` 为例。Spring AI 中 **`getOrder()` 越小，在链路上越靠外**；请求阶段各 Advisor 的 `before` 由外到内依次执行，响应阶段 `after` 由内到外依次执行。

### 3.1 运行时总览（时序）

```mermaid
sequenceDiagram
    participant U as 用户/调用方
    participant LA as LoveApp
    participant CC as ChatClient
    participant L as MyLogger 0
    participant R as ReReading 10
    participant M as MemoryAdvisor
    participant H as ChatHistory 100
    participant CM as 通义千问
    participant T1 as chat_memory_message
    participant T2 as chat_message_history

    U->>LA: doChat(chatId, message)
    LA->>CC: prompt().user(message)<br/>param(CONVERSATION_ID)

    CC->>L: adviseCall 进入
    L->>L: before 打请求日志
    L->>R: nextCall

    R->>R: before 改写 Prompt<br/>context[re2_input_query]=原文
    R->>M: nextCall

    M->>M: before 读窗口记忆 T1<br/>拼历史+本轮 User 进 Prompt<br/>chatMemory.add(本轮)
    M->>H: nextCall

    H->>H: 记录 conversationId、用户原文
    H->>CM: nextCall
    CM-->>H: 助手回复
    H->>T2: appendRound(原文, 回复)

    H-->>M: response
    M->>M: after 写入 Assistant<br/>saveAll 覆盖 T1
    M-->>R: response
    R-->>L: response
    L->>L: after 打响应日志
    L-->>CC: response
    CC-->>LA: content()
    LA-->>U: 回复文本
```

![image-20260518210044248](/Users/w/Documents/image-20260518210044248.png)

### 3.2 请求阶段链路（由外到内 · `before`）

| 步骤 | 组件 | 做什么 | 读哪段代码 |
|------|------|--------|------------|
| ① | `LoveApp.doChat` | 组装 `user(message)`，传入 `CONVERSATION_ID = chatId` | `LoveApp.java` |
| ② | `MyLoggerAdvisor` (0) | `before`：打印本轮请求（此时仍是用户原文） | `MyLoggerAdvisor.before` |
| ③ | `ReReadingAdvisor` (10) | `before`：Prompt 改为 Re2 长文本；`context["re2_input_query"]` = 原文 | `ReReadingAdvisor.before` |
| ④ | `MessageChatMemoryAdvisor` | `before`：从 `chat_memory_message` 加载窗口 → 拼进 Prompt；`chatMemory.add` 本轮 User（Re2 文本） | 框架 `before`（本项目看 `DatabaseChatMemoryRepository`） |
| ⑤ | `ChatHistoryAdvisor` (100) | `before`：无操作（落库在自定义 `adviseCall` 里） | `ChatHistoryAdvisor.before` |
| ⑥ | `ChatModel` | 带着「系统词 + 历史 + Re2 用户句」调用通义千问 | Spring AI 内置 |

### 3.3 响应阶段链路（由内到外 · `after` + 落库）

| 步骤 | 组件 | 做什么 | 落哪张表 |
|------|------|--------|----------|
| ⑦ | `ChatModel` | 返回助手文本 | — |
| ⑧ | `ChatHistoryAdvisor` | `adviseCall` 内：`nextCall` 返回后 `appendRound(原文, 回复)` | `chat_message_history`（INSERT ×2） |
| ⑨ | `MessageChatMemoryAdvisor` | `after`：把 Assistant 写入窗口 → `saveAll` | `chat_memory_message`（先删后插） |
| ⑩ | `ReReadingAdvisor` | `after`：透传，不改写回复 | — |
| ⑪ | `MyLoggerAdvisor` | `after`：打印完整响应 | — |
| ⑫ | `LoveApp` | `call().content()` 返回给调用方 | — |

**嵌套关系（帮助对照源码）**：外层 `adviseCall` 先执行自己的逻辑再 `nextCall` 进内层。实际顺序等价于：

```text
Logger.adviseCall
  ├─ Logger.before
  ├─ Re2.adviseCall
  │    ├─ Re2.before          ← ③
  │    ├─ Memory.adviseCall
  │    │    ├─ Memory.before  ← ④
  │    │    ├─ History.adviseCall
  │    │    │    ├─ 捕获原文   ← ⑧ 前半
  │    │    │    ├─ Model      ← ⑥⑦
  │    │    │    └─ appendRound ← ⑧ 后半
  │    │    └─ Memory.after   ← ⑨
  │    └─ Re2.after           ← ⑩
  └─ Logger.after             ← ⑪
```

要点：

- **全量历史每轮只写 1 条 USER + 1 条 ASSISTANT**（步骤 ⑧），USER 取 `context` 原文，不是 Re2 长文本。
- **窗口记忆**在 ④ 写入本轮 User、⑨ 写入 Assistant，表里是当前 Re2 文本（见 §4.5）。

### 3.4 查询历史链路（HTTP → DB）

与对话写入分离，仅在用户查记录时走这条线：

| 步骤 | 组件 | 做什么 |
|------|------|--------|
| ① | 客户端 | `GET /api/chat/history?chatId=xxx&limit=20` |
| ② | `ChatHistoryController` | 校验参数，组装 `chatId` / `limit` |
| ③ | `ChatHistoryService.listRecent` | 按 `id DESC` 取最近 N 条 → 反转为时间正序 |
| ④ | `ChatHistoryService.count` | 查该会话总条数 `total` |
| ⑤ | `ChatHistoryMessageJpaRepository` | 访问表 `chat_message_history` |
| ⑥ | `ChatHistoryItemVO` | 映射为 API 的 `messages[]` 返回 |

```text
GET /api/chat/history
  → ChatHistoryController.list
  → ChatHistoryService.listRecent / count
  → ChatHistoryMessageJpaRepository
  → chat_message_history
  → JSON（chatId, total, limit, messages）
```

### 3.5 读代码时的类顺序（与链路对应）

建议按下面顺序打开源码，与 §3.2～3.4 的运行时步骤一一对应：

| 顺序 | 类 | 对应链路 | 关注点 |
|------|-----|----------|--------|
| 1 | `LoveApp` | ① 入口 | Advisor 注册顺序、`CONVERSATION_ID` |
| 2 | `ReReadingAdvisor` | ③ | Re2 改写、`re2_input_query` |
| 3 | `ChatHistoryAdvisor` | ⑧ | `adviseCall`、原文落库时机 |
| 4 | `chathistory.entity.ChatHistoryMessageEntity` | ⑧ / 查询⑤ | 全量表字段 |
| 5 | `chathistory.repository.ChatHistoryMessageJpaRepository` | ⑧ / 查询⑤ | 查询 / 清空 SQL |
| 6 | `service.ChatHistoryService` | ⑧ / 查询③④ | `appendRound`、`listRecent` |
| 7 | `controller.ChatHistoryController` | 查询①～⑥ | HTTP 入参出参 |
| 8 | `chathistory.dto.ChatHistoryItemVO` | 查询⑥ | API 返回结构 |

**滑动窗口记忆（轨道 A，步骤 ④⑨）** 可在熟悉全量历史后再读：

| 顺序 | 类 | 对应链路 |
|------|-----|----------|
| A | `ChatMemoryProperties` → `ChatMemoryConfig` | Bean 装配 |
| B | `DatabaseChatMemoryRepository` | ④⑨ 读写 `chat_memory_message` |
| C | `ChatMemoryMessageEntity` + `ChatMessageCodec` | 实体与编解码 |
| D | `MessageChatMemoryAdvisor`（Spring AI） | `before` / `after` 语义 |

---

## 4. Advisor 链（实现细节）

### 4.1 注册方式（`LoveApp`）

```java
.defaultAdvisors(
    myLoggerAdvisor,           // order 0
    reReadingAdvisor,          // order 10
    MessageChatMemoryAdvisor.builder(chatMemory).build(),
    chatHistoryAdvisor         // order 100
)
```

每次调用必须传入会话 ID：

```java
.advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
```

### 4.2 各 Advisor 职责

| Advisor | order | 职责 |
|---------|-------|------|
| `MyLoggerAdvisor` | 0 | 请求/响应日志；流式用 `ChatClientMessageAggregator` 聚合成一条再打日志 |
| `ReReadingAdvisor` | 10 | Re2：改写 UserMessage；`context` 存 `re2_input_query`（原文） |
| `MessageChatMemoryAdvisor` | 默认 | `before`：加载历史 + 写入本轮 User；`after`：写入 Assistant |
| `ChatHistoryAdvisor` | 100 | 重写 `adviseCall` / `adviseStream`：模型返回后 `appendRound` |
| `ChatModelCallAdvisor` | 框架内置 | 真正调用大模型 |

### 4.3 `ChatHistoryAdvisor` 为何重写 `adviseCall`？

默认 `BaseAdvisor` 流程是 `before → next → after`。全量历史需要在 **整轮调用结束后** 同时拿到用户输入与助手回复，因此：

- 在 `adviseCall` 入口用 `resolveUserTextForHistory(request)` 固定本轮要落库的**用户原文**；
- `chain.nextCall(request)` 走完整内层链（含 Re2、Memory、模型）；
- 返回后用 `appendRound` 写入数据库。

流式路径同理，用 `ChatClientMessageAggregator` 聚合后再落库。

### 4.4 Re2 与落库：不会存两遍用户消息

**常见误解**：Re2 把原文放进 `context`，又把改写文本放进 Prompt，是不是会落库两次？

**不会。** 全量历史由 `ChatHistoryAdvisor` 单独负责，每轮只调用一次 `appendRound`：

```java
// 优先读 ReReadingAdvisor 写入的原文
Object original = request.context().get(ReReadingAdvisor.RE2_INPUT_QUERY_KEY);
// 若无 Re2（未启用或空输入），再回退到 Prompt 中的 UserMessage
```

| 位置 | 存的内容 |
|------|----------|
| Prompt → 模型 | Re2 改写后的长文本 |
| `context["re2_input_query"]` | 用户原文（不落库，仅请求内传递） |
| `chat_message_history` | **仅原文** + 助手回复，每轮各 1 条 |

改写示例（逻辑示意）：

```text
原文：我很难过

发给模型：
我很难过
Read the question again: 我很难过

历史表 USER 行：我很难过   ← 不是 Re2 那段
```

### 4.5 窗口记忆表里的用户消息（需注意）

`MessageChatMemoryAdvisor` 在 `before` 里对 `request.prompt().getUserMessage()` 做 `chatMemory.add`，此时 Prompt **已被 Re2 改写**，因此 `chat_memory_message` 里窗口中的 USER 行目前是 **Re2 文本**。

这是刻意分工下的取舍：

- **全量历史表**：给人看 → 存原文；
- **窗口表**：给模型当下文 → 存的是「模型当时实际看到的那句用户话」（含 Re2）。

若希望窗口里也存原文，需要自定义 Memory Advisor 或在 Re2 之后、Memory 之前还原 UserMessage，属于进阶改造，当前文档仅作说明。

---

## 5. 记忆模块实现

### 5.1 分层与类职责

```text
LoveApp
  └─ MessageChatMemoryAdvisor
       └─ MessageWindowChatMemory（滑动窗口 maxMessages）
            └─ ChatMemoryRepository（三选一）
                 ├─ InMemoryChatMemoryRepository
                 ├─ FileBasedChatMemoryRepository
                 └─ DatabaseChatMemoryRepository
```

| 类 | 职责 |
|----|------|
| `ChatMemoryConfig` | 按 `app.chat-memory.type` 装配 Repository + `ChatMemory` Bean |
| `ChatMemoryProperties` | 绑定 `type` / `file-dir` / `max-messages` |
| `ChatMessageCodec` | `Message` ↔ `messageType` + `content` |
| `DatabaseChatMemoryRepository` | JPA 读写 `chat_memory_message` |
| `FileBasedChatMemoryRepository` | 每会话一个 JSON 文件 |
| `service.ChatHistoryService` | 全量历史的 append / 查询 / 清空 |
| `ChatHistoryAdvisor` | 挂到 ChatClient，桥接模型调用与历史落库 |

### 5.2 包结构

```text
chatMemory/          # 轨道 A：滑动窗口记忆（给模型）
├── ChatMemoryConfig.java
├── ChatMemoryProperties.java
├── ChatMessageCodec.java
├── DatabaseChatMemoryRepository.java
├── FileBasedChatMemoryRepository.java
├── entity/ChatMemoryMessageEntity.java
└── repository/ChatMemoryMessageJpaRepository.java

chathistory/         # 轨道 B：全量历史（持久化模型）
├── entity/ChatHistoryMessageEntity.java
├── repository/ChatHistoryMessageJpaRepository.java
└── dto/ChatHistoryItemVO.java

service/             # 业务服务层
└── ChatHistoryService.java

advisor/             # ChatClient 拦截链
├── MyLoggerAdvisor.java
├── ReReadingAdvisor.java
└── ChatHistoryAdvisor.java

controller/
└── ChatHistoryController.java
```

### 5.3 窗口记忆的保存策略

`DatabaseChatMemoryRepository.saveAll`：

1. `DELETE` 该 `conversation_id` 下所有行；
2. 将当前窗口内消息按 `message_index` 批量 `INSERT`。

与 Spring AI `MessageWindowChatMemory` 的「全量覆盖」语义一致，避免删窗口后库里仍残留旧行。

### 5.4 全量历史的保存策略

`ChatHistoryService.appendRound`：

```java
append(conversationId, "USER", userContent);
append(conversationId, "ASSISTANT", assistantContent);
```

每条一行、只插入；`listRecent` 按 `id DESC` 取最近 N 条再反转为时间正序。

---

## 6. 配置说明

`application.yaml`：

```yaml
app:
  chat-memory:
    type: database          # memory | file | database（默认 database）
    file-dir: ./data/chat-memory
    max-messages: 10

spring:
  servlet:
    context-path: /api      # 接口前缀，见下文 API 路径
```

| type | 实现 | 适用场景 |
|------|------|----------|
| `memory` | `InMemoryChatMemoryRepository` | 单测、临时调试；重启丢失 |
| `file` | `FileBasedChatMemoryRepository` | 单机、无 DB；`./data/chat-memory/{chatId}.json` |
| `database` | `DatabaseChatMemoryRepository` | **生产推荐**；多实例共享 PostgreSQL |

修改 `type` 后重启即可，无需改 `LoveApp`。

---

## 7. 数据库表结构

### 7.1 `chat_memory_message`（窗口）

| 字段 | 说明 |
|------|------|
| `conversation_id` | 业务 `chatId` |
| `message_index` | 会话内顺序，从 0 起 |
| `message_type` | USER / ASSISTANT / SYSTEM |
| `content` | 正文 |
| `created_at` | 写入时间 |

### 7.2 `chat_message_history`（全量）

| 字段 | 说明 |
|------|------|
| `conversation_id` | 业务 `chatId` |
| `message_type` | USER / ASSISTANT |
| `content` | 正文（USER 为原文） |
| `created_at` | 写入时间 |

建表：JPA `ddl-auto=update`，启动连上 PostgreSQL 即可。

### 7.3 常用 SQL

```sql
-- 窗口记忆
SELECT message_index, message_type, content
FROM chat_memory_message
WHERE conversation_id = 'user-001'
ORDER BY message_index;

-- 全量历史（最近 20 条）
SELECT id, message_type, content, created_at
FROM chat_message_history
WHERE conversation_id = 'user-001'
ORDER BY id DESC
LIMIT 20;
```

---

## 8. HTTP 接口（全量历史）

Controller 映射为 `/chat/history`，全局前缀 `context-path: /api`：

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/chat/history?chatId=xxx&limit=20` | 最近 N 条，时间正序 |
| GET | `/api/chat/history/conversations` | 有记录的会话 ID 列表 |
| DELETE | `/api/chat/history?chatId=xxx` | 清空某会话全量历史 |

响应字段：`chatId`、`total`（总条数）、`limit`、`messages[]`。

---

## 9. 测试与验证

```java
@SpringBootTest
class LoveApp12RoundTest {
    @Autowired LoveApp loveApp;

    @Test
    void testMultiTurnMemory() {
        String chatId = "memory-test-001";
        loveApp.doChat(chatId, "我叫小明，单身");
        loveApp.doChat(chatId, "你还记得我叫什么吗？");
    }
}
```

- IDEA 跑测试需在 Run Configuration 配置 `DASHSCOPE_API_KEY`（不会读 `~/.zshrc`）。
- 跑完后查 `chat_message_history`：每轮应只有 **一条 USER（原文）** + **一条 ASSISTANT**。

---

## 10. 面试常见问题（含参考答案）

### Q1：为什么不用一张表存所有消息？

**答**：职责分离。窗口表要配合 `saveAll` 删旧留新，适合「给模型的短期上下文」；全量表要 append-only，适合「审计/展示」。合并会导致要么查询复杂，要么误删历史。

### Q2：`MessageWindowChatMemory` 和自定义 `ChatMemory` 的区别？

**答**：项目采用 Spring AI 标准组合：`MessageChatMemoryAdvisor` + `MessageWindowChatMemory` + `ChatMemoryRepository`。窗口逻辑、Advisor 挂钩由框架完成；我们只实现 Repository 的持久化（DB/File/Memory）。

### Q3：`saveAll` 先删后插，会不会有并发问题？

**答**：单会话维度覆盖写，高并发下同 `conversationId` 可能后写覆盖先写。生产可加乐观锁、按会话串行化，或改用增量 append + 读时裁剪（与全量历史类似）。

### Q4：`chatId` 和 `CONVERSATION_ID` 什么关系？

**答**：业务上的 `chatId` 通过 `.param(ChatMemory.CONVERSATION_ID, chatId)` 传入，即 Spring AI 记忆模块的 `conversationId`，也是两张表的 `conversation_id`。

### Q5：Advisor 的 `order` 怎么理解？

**答**：数值越小，`before` 越早执行。Re2(10) 在 Memory 之前改写 Prompt；ChatHistory(100) 包在外层，在整轮结束后落库。

### Q6：Re2 会不会导致历史里用户消息存两遍？

**答**：不会。Re2 只改 Prompt；原文在 `context`。`ChatHistoryAdvisor` 每轮 `appendRound` 一次，且优先读 `re2_input_query` 存原文。可能「看起来重复」的是窗口表里存了 Re2 长文本，那是给模型上下文用的另一张表。

### Q7：流式对话怎么落库？

**答**：`ChatHistoryAdvisor.adviseStream` 用 `ChatClientMessageAggregator` 把流式 chunk 聚合成完整回复后再 `appendRound`，与同步 `adviseCall` 语义一致。

### Q8：为什么 `ChatHistoryAdvisor` 不放在 `after` 里用默认链路？

**答**：需要在 `adviseCall` 入口捕获「本轮用户原文」（Re2 之前已通过 context 传递），并在 `nextCall` 完成后拿到完整 Assistant 文本；自定义 `adviseCall` 更直观，也避免 context 在 response 上未合并导致丢字段。

### Q9：多实例部署怎么共享记忆？

**答**：`database` 模式多实例连同一 PostgreSQL 即可共享窗口记忆；`memory` 各实例独立；`file` 需共享文件系统。全量历史表同样依赖 DB。

### Q10：`max-messages: 10` 是 10 轮对话吗？

**答**：是 **10 条 Message**（USER、ASSISTANT 各算一条），大约 5 轮问答。可按模型上下文与成本调整。

---

## 11. 运维 FAQ

**Q：重启后记忆没了？**  
检查 `app.chat-memory.type` 是否为 `memory`；生产用 `database` 或 `file`。

**Q：换了 chatId 模型说不记得？**  
正常，不同 `chatId` 是不同会话。

**Q：窗口表只有 10 条，API 能查 20 条？**  
查的是 `chat_message_history` 全量表；`total` 为完整条数。

**Q：历史里 USER 内容带 “Read the question again”？**  
说明落库未读 context 原文；当前实现应已修复为读 `re2_input_query`。若仍出现，检查 Re2 是否执行、`ChatHistoryAdvisor` 是否最新。

---

## 12. 相关链接

- [Spring AI Chat Memory](https://docs.spring.io/spring-ai/reference/api/chat-memory.html)
- 配置：`src/main/resources/application.yaml`
- 业务入口：`com.ai.ailoveassistant.app.LoveApp`
- Re2：`com.ai.ailoveassistant.advisor.ReReadingAdvisor`
- 全量历史 Service：`com.ai.ailoveassistant.service.ChatHistoryService`
- 全量历史 Advisor：`com.ai.ailoveassistant.advisor.ChatHistoryAdvisor`
