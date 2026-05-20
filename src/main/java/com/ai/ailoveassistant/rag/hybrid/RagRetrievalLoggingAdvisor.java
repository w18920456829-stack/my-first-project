package com.ai.ailoveassistant.rag.hybrid;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * RAG 命中情况「只打日志」的 Advisor，<b>不参与检索、不改 Prompt</b>。
 * <p>
 * <b>为什么分 before 和 after 两套逻辑？</b>
 * <table border="1">
 *   <tr><th>模式</th><th>谁写入检索结果</th><th>写在哪</th><th>本类从哪读</th></tr>
 *   <tr>
 *     <td>混合</td>
 *     <td>HybridKnowledgeAdvisor</td>
 *     <td>request.context（before 阶段）</td>
 *     <td>{@link #before} order=55</td>
 *   </tr>
 *   <tr>
 *     <td>仅本地</td>
 *     <td>QuestionAnswerAdvisor</td>
 *     <td>response.context（模型调用后的 after）</td>
 *     <td>{@link #after}</td>
 *   </tr>
 * </table>
 * <p>
 * 因此：混合模式看日志请在 before 链里找「混合 RAG 检索」；仅本地模式在 after 里找「本地 RAG 检索」。
 */
@Slf4j
@Component
@ConditionalOnExpression("${app.rag.local.enabled:true} == true || ${app.rag.cloud.enabled:false} == true")
public class RagRetrievalLoggingAdvisor implements BaseAdvisor {

    /**
     * 比 Hybrid(49) 大、比 ChatHistory(100) 小。
     * 混合模式下必须在 Hybrid 写入 context 之后再执行本 before。
     */
    @Override
    public int getOrder() {
        return 55;
    }

    /**
     * 混合模式专用：Hybrid 已在 context 里放好 RETRIEVED_DOCUMENTS / LOCAL / CLOUD。
     */
    @Override
    @SuppressWarnings("unchecked")
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        Object hybrid = request.context().get(RagAdvisorKeys.RETRIEVED_DOCUMENTS);
        // 只有 Hybrid 模式会往 request.context 写这个 key；仅本地模式这里为 null，直接跳过
        if (hybrid instanceof List<?> list) {
            if (list.isEmpty()) {
                log.info("混合 RAG 检索：未命中知识库切片");
            } else {
                int local = request.context().get(RagAdvisorKeys.LOCAL_DOCUMENTS) instanceof List<?> l ? l.size() : 0;
                int cloud = request.context().get(RagAdvisorKeys.CLOUD_DOCUMENTS) instanceof List<?> c ? c.size() : 0;
                log.info("混合 RAG 检索：合计命中 {} 条（本地 {}，云 {}）", list.size(), local, cloud);
            }
        }
        return request;
    }

    /**
     * 仅本地模式（或少数把结果写在 response 上的情况）从 response.context 读。
     */
    @Override
    @SuppressWarnings("unchecked")
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        if (response == null || response.context() == null) {
            return response;
        }

        // 若 Hybrid 将来也把结果抄到 response，这里会先命中
        Object hybrid = response.context().get(RagAdvisorKeys.RETRIEVED_DOCUMENTS);
        if (hybrid instanceof List<?> hybridList) {
            logRetrieval("混合", hybridList,
                    response.context().get(RagAdvisorKeys.LOCAL_DOCUMENTS),
                    response.context().get(RagAdvisorKeys.CLOUD_DOCUMENTS));
            return response;
        }

        // 仅本地：QuestionAnswerAdvisor 的标准 key
        Object qa = response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        if (qa instanceof List<?> qaList) {
            logRetrieval("本地", qaList, qaList, null);
        }
        return response;
    }

    private void logRetrieval(String mode, List<?> all, Object local, Object cloud) {
        int count = all != null ? all.size() : 0;
        if (count == 0) {
            log.info("{} RAG 检索：未命中知识库切片", mode);
            return;
        }
        int localCount = local instanceof List<?> l ? l.size() : 0;
        int cloudCount = cloud instanceof List<?> c ? c.size() : 0;
        log.info("{} RAG 检索：合计命中 {} 条（本地 {}，云 {}）", mode, count, localCount, cloudCount);
        if (all != null) {
            for (int i = 0; i < all.size(); i++) {
                if (all.get(i) instanceof Document doc) {
                    Object title = doc.getMetadata().get("title");
                    Object file = doc.getMetadata().get("filename");
                    if (file == null) {
                        file = doc.getMetadata().get("doc_name");
                    }
                    log.debug("  RAG[{}] file={}, title={}, len={}",
                            i, file, title, doc.getText() != null ? doc.getText().length() : 0);
                }
            }
        }
    }
}
