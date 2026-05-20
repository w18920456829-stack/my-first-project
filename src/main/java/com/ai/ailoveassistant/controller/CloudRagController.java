package com.ai.ailoveassistant.controller;

import com.ai.ailoveassistant.common.BaseResponse;
import com.ai.ailoveassistant.common.ResultUtils;
import com.ai.ailoveassistant.rag.cloud.CloudRagProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 云 RAG 联调接口：不经过 LoveApp / Advisor 链，直接调用百炼 Retrieve。
 * <p>
 * 用于验证：API Key、indexId、workspaceId 是否正确，与对话逻辑无关。
 * 对话时的云检索在 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor}
 * 或 {@link com.alibaba.cloud.ai.advisor.DocumentRetrievalAdvisor} 中完成。
 */
@Tag(name = "云 RAG 知识库")
@RestController
@RequestMapping("/rag/cloud")
@ConditionalOnProperty(prefix = "app.rag.cloud", name = "enabled", havingValue = "true")
@ConditionalOnBean(DocumentRetriever.class)
public class CloudRagController {

    private final CloudRagProperties cloudRagProperties;

    /** 与 HybridKnowledgeAdvisor 注入的是同一个 bailianDocumentRetriever Bean */
    private final DocumentRetriever bailianDocumentRetriever;

    public CloudRagController(CloudRagProperties cloudRagProperties,
                              DocumentRetriever bailianDocumentRetriever) {
        this.cloudRagProperties = cloudRagProperties;
        this.bailianDocumentRetriever = bailianDocumentRetriever;
    }

    @Operation(summary = "云知识库配置状态")
    @GetMapping("/status")
    public BaseResponse<Map<String, Object>> status() {
        Map<String, Object> data = new HashMap<>();
        data.put("cloudRagEnabled", cloudRagProperties.isEnabled());
        data.put("indexId", cloudRagProperties.getIndexId());
        data.put("indexName", cloudRagProperties.getIndexName());
        data.put("workspaceId", cloudRagProperties.getWorkspaceId());
        data.put("rerankTopN", cloudRagProperties.getRerankTopN());
        return ResultUtils.success(data);
    }

    @Operation(summary = "测试百炼云知识库检索")
    @GetMapping("/retrieve")
    public BaseResponse<List<Map<String, Object>>> retrieve(
            @RequestParam(defaultValue = "异地恋如何维持信任？") String query) {
        // 与 HybridKnowledgeAdvisor.retrieveCloud 内部调用相同
        List<Document> documents = bailianDocumentRetriever.retrieve(new Query(query));
        List<Map<String, Object>> items = documents.stream()
                .map(doc -> {
                    Map<String, Object> item = new HashMap<>();
                    item.put("text", doc.getText());
                    item.put("metadata", doc.getMetadata());
                    return item;
                })
                .toList();
        return ResultUtils.success(items);
    }
}
