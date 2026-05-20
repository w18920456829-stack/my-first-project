package com.ai.ailoveassistant.rag;

import com.ai.ailoveassistant.rag.local.index.KnowledgeIndexService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class KnowledgeIndexServiceTest {

    @Autowired
    KnowledgeIndexService knowledgeIndexService;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Test
    void indexKnowledgeBase_idempotent() {
        KnowledgeIndexService.IndexResult first = knowledgeIndexService.indexKnowledgeBase();
        assertTrue(first.success());
        assertTrue(first.filesProcessed() > 0);

        KnowledgeIndexService.IndexResult second = knowledgeIndexService.indexKnowledgeBase();
        assertTrue(second.success());
        assertTrue(second.chunksIndexed() == 0, "第二次应全部跳过，新写入为 0");

        Long vectorCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM vector_store", Long.class);
        assertTrue(vectorCount != null && vectorCount > 0);
    }
}
