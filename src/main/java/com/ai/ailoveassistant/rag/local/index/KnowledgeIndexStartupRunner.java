package com.ai.ailoveassistant.rag.local.index;

import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 应用启动后异步触发本地知识库索引（{@link KnowledgeIndexService#indexKnowledgeBase()}）。
 * <p>
 * 与对话链路解耦：索引失败时默认只打日志（{@code fail-on-index-error=false}），不阻断 Web 服务启动。
 * </p>
 */
@Slf4j
@Component
@Order(100)
@ConditionalOnProperty(prefix = "app.rag.local", name = {"enabled", "index-on-startup"}, havingValue = "true", matchIfMissing = true)
public class KnowledgeIndexStartupRunner implements ApplicationRunner {

    private final LocalRagProperties localRagProperties;
    private final KnowledgeIndexService knowledgeIndexService;

    public KnowledgeIndexStartupRunner(LocalRagProperties localRagProperties,
                                       KnowledgeIndexService knowledgeIndexService) {
        this.localRagProperties = localRagProperties;
        this.knowledgeIndexService = knowledgeIndexService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!localRagProperties.isEnabled()) {
            log.info("app.rag.local.enabled=false，跳过本地知识库索引");
            return;
        }
        try {
            KnowledgeIndexService.IndexResult result = knowledgeIndexService.indexKnowledgeBase();
            log.info("启动索引结果: {}", result);
        } catch (Exception e) {
            log.error("知识库索引失败", e);
            if (localRagProperties.isFailOnIndexError()) {
                throw new IllegalStateException("知识库索引失败，应用终止启动", e);
            }
        }
    }
}
