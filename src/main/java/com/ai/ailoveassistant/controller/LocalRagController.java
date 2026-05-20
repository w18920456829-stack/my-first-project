package com.ai.ailoveassistant.controller;

import com.ai.ailoveassistant.common.BaseResponse;
import com.ai.ailoveassistant.common.ResultUtils;
import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import com.ai.ailoveassistant.rag.local.index.KnowledgeIndexService;
import com.ai.ailoveassistant.rag.local.index.RagIndexRecordJpaRepository;
import com.ai.ailoveassistant.rag.local.index.RagSourceFileJpaRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 本地 pgvector 知识库运维接口。
 */
@Tag(name = "本地 RAG 知识库")
@RestController
@RequestMapping("/rag/local")
@ConditionalOnProperty(prefix = "app.rag.local", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LocalRagController {

    private final LocalRagProperties localRagProperties;
    private final KnowledgeIndexService knowledgeIndexService;
    private final RagIndexRecordJpaRepository indexRecordRepository;
    private final RagSourceFileJpaRepository sourceFileRepository;
    private final JdbcTemplate jdbcTemplate;

    public LocalRagController(LocalRagProperties localRagProperties,
                              KnowledgeIndexService knowledgeIndexService,
                              RagIndexRecordJpaRepository indexRecordRepository,
                              RagSourceFileJpaRepository sourceFileRepository,
                              JdbcTemplate jdbcTemplate) {
        this.localRagProperties = localRagProperties;
        this.knowledgeIndexService = knowledgeIndexService;
        this.indexRecordRepository = indexRecordRepository;
        this.sourceFileRepository = sourceFileRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Operation(summary = "本地知识库索引状态")
    @GetMapping("/status")
    public BaseResponse<Map<String, Object>> status() {
        Integer pgvector = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_extension WHERE extname = 'vector'", Integer.class);
        boolean pgvectorInstalled = pgvector != null && pgvector > 0;
        long vectorRows = 0;
        if (pgvectorInstalled) {
            try {
                Long count = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM vector_store", Long.class);
                vectorRows = count != null ? count : 0;
            } catch (Exception ignored) {
                vectorRows = -1;
            }
        }

        Map<String, Object> data = new HashMap<>();
        data.put("localRagEnabled", localRagProperties.isEnabled());
        data.put("pgvectorInstalled", pgvectorInstalled);
        data.put("indexRecordCount", indexRecordRepository.count());
        data.put("sourceFileCount", sourceFileRepository.count());
        data.put("vectorStoreRowCount", vectorRows);
        data.put("markdownLocation", localRagProperties.getMarkdownLocation());
        return ResultUtils.success(data);
    }

    @Operation(summary = "手动触发本地知识库索引（幂等）")
    @PostMapping("/index")
    public BaseResponse<KnowledgeIndexService.IndexResult> index() {
        return ResultUtils.success(knowledgeIndexService.indexKnowledgeBase());
    }
}
