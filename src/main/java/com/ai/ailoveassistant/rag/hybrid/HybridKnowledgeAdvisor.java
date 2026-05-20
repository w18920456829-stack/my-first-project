package com.ai.ailoveassistant.rag.hybrid;

import com.ai.ailoveassistant.advisor.ReReadingAdvisor;
import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 混合 RAG 的核心：在<b>一次</b>对话请求里，先后查「本地 pgvector」和「百炼云库」，把结果合并进用户消息。
 * <p>
 * <b>输入 / 输出（便于对照代码）</b>
 * <pre>
 *  输入 ChatClientRequest：
 *    - prompt 里已有 system + user（user 可能已被 Re2 改写成复读格式）
 *    - context 里可能有 Re2_INPUT_QUERY_KEY = 用户打字原文
 *
 *  输出 ChatClientRequest（mutate 后）：
 *    - user 消息变成一大段：【本地资料】【云资料】+ 用户原问题
 *    - context 里写入 RagAdvisorKeys.* 供日志 Advisor 读取
 * </pre>
 * <p>
 * <b>Bean 何时存在？</b> 以下全部为 true：
 * <ul>
 *   <li>app.rag.hybrid.enabled=true（默认 true）</li>
 *   <li>app.rag.local.enabled=true</li>
 *   <li>app.rag.cloud.enabled=true</li>
 *   <li>容器里已有 VectorStore 和 DocumentRetriever（云配置类创建）</li>
 * </ul>
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.rag.hybrid", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "app.rag.local", name = "enabled", havingValue = "true", matchIfMissing = true)
@ConditionalOnProperty(prefix = "app.rag.cloud", name = "enabled", havingValue = "true")
@ConditionalOnBean({VectorStore.class, DocumentRetriever.class})
public class HybridKnowledgeAdvisor implements BaseAdvisor {

    /** 本地 FAQ 向量库（PostgreSQL pgvector，由 Spring AI 自动配置） */
    private final VectorStore vectorStore;

    /**
     * 百炼检索客户端，即 CloudRagConfig 里注册的 bailianDocumentRetriever。
     * 类型是接口 DocumentRetriever，注入时不写 @Qualifier 因为容器里通常只有一个实现。
     */
    private final DocumentRetriever bailianDocumentRetriever;

    /** 本地检索参数：topK、similarityThreshold */
    private final LocalRagProperties localRagProperties;

    /** 混合模式 Prompt 模板（含 {local_context} {cloud_context} {query}） */
    private final HybridRagProperties hybridRagProperties;

    public HybridKnowledgeAdvisor(VectorStore vectorStore,
                                  DocumentRetriever bailianDocumentRetriever,
                                  LocalRagProperties localRagProperties,
                                  HybridRagProperties hybridRagProperties) {
        this.vectorStore = vectorStore;
        this.bailianDocumentRetriever = bailianDocumentRetriever;
        this.localRagProperties = localRagProperties;
        this.hybridRagProperties = hybridRagProperties;
    }

    @Override
    public int getOrder() {
        // 必须在 Re2(10) 之后：先让 Re2 把用户原文放进 context，本类才能 resolveQuery
        // 必须在 RagRetrievalLoggingAdvisor(55) 之前：先检索并写入 context，日志类才能读到
        return hybridRagProperties.getAdvisorOrder();
    }

    /**
     * 对话调用模型前的钩子：检索 + 改 Prompt。不调用 chain.next（由框架在 before 链结束后继续）。
     */
    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        // ---------- 第 1 步：确定「用哪句话去向量库/search」----------
        String query = resolveQuery(request);
        if (!StringUtils.hasText(query)) {
            // 没有用户问题就不检索，原样放行
            return request;
        }

        // ---------- 第 2 步：双库并行检索（先本地后云，串行执行；任一侧失败返回空列表）----------
        List<Document> localDocs = retrieveLocal(query);
        List<Document> cloudDocs = retrieveCloud(query);

        // 两侧都没命中：不改动 Prompt，模型当普通聊天
        if (localDocs.isEmpty() && cloudDocs.isEmpty()) {
            log.debug("混合 RAG：本地与云均未命中 query={}", query);
            return request;
        }

        log.info("混合 RAG：本地命中 {} 条，云命中 {} 条", localDocs.size(), cloudDocs.size());

        // ---------- 第 3 步：把 Document 列表转成可读的大段文本 ----------
        String localText = formatDocuments(localDocs, "（本地无命中）");
        String cloudText = formatDocuments(cloudDocs, "（云库无命中）");

        // ---------- 第 4 步：套模板，得到「新的用户消息」全文 ----------
        // 模型最终看到的 user 内容 = 资料 + 原问题，而不是只有一句短问
        String augmentedUserText = hybridRagProperties.getContextPromptTemplate()
                .replace("{local_context}", localText)
                .replace("{cloud_context}", cloudText)
                .replace("{query}", query);

        // ---------- 第 5 步：合并 Document 列表，写入 context（给日志用）----------
        List<Document> merged = new ArrayList<>(localDocs.size() + cloudDocs.size());
        merged.addAll(localDocs);
        merged.addAll(cloudDocs);

        Map<String, Object> context = new HashMap<>(request.context());
        context.put(RagAdvisorKeys.RETRIEVED_DOCUMENTS, merged);
        context.put(RagAdvisorKeys.LOCAL_DOCUMENTS, localDocs);
        context.put(RagAdvisorKeys.CLOUD_DOCUMENTS, cloudDocs);

        // ---------- 第 6 步：只替换「最后一条 UserMessage」，system 等不动 ----------
        List<Message> newMessages = replaceLastUserMessage(request.prompt().getInstructions(), augmentedUserText);

        return request.mutate()
                .prompt(new Prompt(newMessages))
                .context(context)
                .build();
    }

  /** 混合模式不改写模型回复，检索结果已在 before 阶段注入完毕 */
    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        return response;
    }

    /**
     * 本地检索：与 QuestionAnswerAdvisor 内部逻辑相同，都是 similaritySearch。
     */
    private List<Document> retrieveLocal(String query) {
        try {
            return vectorStore.similaritySearch(SearchRequest.builder()
                    .query(query)
                    .topK(localRagProperties.getTopK())
                    .similarityThreshold(localRagProperties.getSimilarityThreshold())
                    .build());
        } catch (Exception e) {
            // 不抛异常：例如 DB 挂了时仍可用云库回答
            log.warn("本地 RAG 检索失败: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 云检索：HTTP 调百炼 Retrieve，由 DashScopeDocumentRetriever 封装。
     */
    private List<Document> retrieveCloud(String query) {
        try {
            // Query 是 Spring AI 的轻量包装，里面就是用户问题字符串
            return bailianDocumentRetriever.retrieve(new Query(query));
        } catch (Exception e) {
            log.warn("百炼云 RAG 检索失败: {}", e.getMessage());
            return List.of();
        }
    }

    /**
     * 取出「适合拿去做检索」的 query 文本。
     * <p>
     * <b>为什么要绕一层？</b> Re2 Advisor 执行后，Prompt 里的 UserMessage 可能变成：
     * 「请重新阅读问题：xxx … 原问题：xxx」这种长串。用长串做 embedding 检索，相似度会变差。
     * Re2 会把用户最初输入存到 context[RE2_INPUT_QUERY_KEY]，这里优先读它。
     */
    private static String resolveQuery(ChatClientRequest request) {
        Object raw = request.context().get(ReReadingAdvisor.RE2_INPUT_QUERY_KEY);
        if (raw instanceof String s && StringUtils.hasText(s)) {
            return s.trim();
        }
        // 兜底：没有 Re2 时，取 Prompt 里最后一条用户消息
        for (int i = request.prompt().getInstructions().size() - 1; i >= 0; i--) {
            Message message = request.prompt().getInstructions().get(i);
            if (message instanceof UserMessage user && StringUtils.hasText(user.getText())) {
                return user.getText().trim();
            }
        }
        return "";
    }

    /**
     * 从后往前找第一条 UserMessage 并替换文本；找不到则 append 一条新的 UserMessage。
     * <p>
     * 不能改 system：恋爱专家角色设定仍在 system 里；只把「用户说了什么」换成带资料的版本。
     */
    private static List<Message> replaceLastUserMessage(List<Message> messages, String newText) {
        List<Message> copy = new ArrayList<>(messages);
        for (int i = copy.size() - 1; i >= 0; i--) {
            if (copy.get(i) instanceof UserMessage) {
                copy.set(i, new UserMessage(newText));
                return copy;
            }
        }
        copy.add(new UserMessage(newText));
        return copy;
    }

    /** 多条切片用 --- 分隔，便于模型区分条目 */
    private static String formatDocuments(List<Document> documents, String emptyPlaceholder) {
        if (documents == null || documents.isEmpty()) {
            return emptyPlaceholder;
        }
        return documents.stream()
                .map(HybridKnowledgeAdvisor::formatOneDocument)
                .collect(Collectors.joining("\n\n---\n\n"));
    }

    /**
     * 单条切片格式化：先打出来源文件名，再打正文。
     * 本地切片 metadata 一般是 filename；百炼返回 doc_name / title。
     */
    private static String formatOneDocument(Document doc) {
        StringBuilder sb = new StringBuilder();
        Object file = doc.getMetadata().get("filename");
        if (file == null) {
            file = doc.getMetadata().get("doc_name");
        }
        if (file == null) {
            file = doc.getMetadata().get("title");
        }
        if (file != null) {
            sb.append("[").append(file).append("]\n");
        }
        sb.append(doc.getText() != null ? doc.getText() : "");
        return sb.toString();
    }
}
