package com.ai.ailoveassistant.rag;

import com.ai.ailoveassistant.app.LoveApp;
import com.ai.ailoveassistant.rag.local.index.KnowledgeIndexService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RAG 端到端：索引 + 带知识库检索的对话（不经过 HTTP Controller）。
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LoveAppRagChatTest {

    @Autowired
    KnowledgeIndexService knowledgeIndexService;

    @Autowired
    LoveApp loveApp;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @BeforeAll
    void ensureIndexed() {
        KnowledgeIndexService.IndexResult result = knowledgeIndexService.indexKnowledgeBase();
        assertTrue(result.success());
    }

    @Test
    void doChat_shouldUseKnowledgeBase() {
        Long vectors = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM vector_store", Long.class);
        assertNotNull(vectors);
        assertTrue(vectors > 0, "vector_store 应有数据，当前=" + vectors);

        String reply = loveApp.doChat(
                "rag-e2e-test-001",
                "我是单身，如何提升自身魅力吸引潜在伴侣？请结合具体建议回答。"
        );
        assertNotNull(reply);
        assertTrue(reply.length() > 20, "应有实质回复");
        System.out.println("=== RAG 对话回复 ===");
        System.out.println(reply);
    }
}
