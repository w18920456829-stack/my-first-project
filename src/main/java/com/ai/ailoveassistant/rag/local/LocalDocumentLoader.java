package com.ai.ailoveassistant.rag.local;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.markdown.MarkdownDocumentReader;
import org.springframework.ai.reader.markdown.config.MarkdownDocumentReaderConfig;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地知识库<b>加载与切片</b>（不负责向量化）。
 * <p>
 * 使用 Spring AI {@link MarkdownDocumentReader}：按标题层级（含 {@code ####} FAQ 问句）切分。
 * 向量化与入库见 {@link com.ai.ailoveassistant.rag.local.index.KnowledgeIndexService}。
 * </p>
 */
@Component
@Slf4j
@ConditionalOnProperty(prefix = "app.rag.local", name = "enabled", havingValue = "true", matchIfMissing = true)
public class LocalDocumentLoader {

    private final ResourcePatternResolver resourcePatternResolver;
    private final LocalRagProperties localRagProperties;

    public LocalDocumentLoader(ResourcePatternResolver resourcePatternResolver,
                               LocalRagProperties localRagProperties) {
        this.resourcePatternResolver = resourcePatternResolver;
        this.localRagProperties = localRagProperties;
    }

    public List<Document> loadMarkdowns() {
        List<Document> allDocuments = new ArrayList<>();
        try {
            Resource[] resources = resourcePatternResolver.getResources(localRagProperties.getMarkdownLocation());
            if (resources.length == 0) {
                log.warn("未找到本地 Markdown，pattern={}", localRagProperties.getMarkdownLocation());
                return allDocuments;
            }
            for (Resource resource : resources) {
                String fileName = resource.getFilename();
                allDocuments.addAll(loadMarkdownsFromResource(resource, fileName));
            }
            log.info("本地 Markdown 加载完成，共 {} 个文件、{} 个切片", resources.length, allDocuments.size());
        } catch (IOException e) {
            log.error("本地 Markdown 加载失败, pattern={}", localRagProperties.getMarkdownLocation(), e);
        }
        return allDocuments;
    }

    public List<Document> loadMarkdownsFromResource(Resource resource, String fileName) throws IOException {
        if (!resource.exists()) {
            log.warn("资源不存在: {}", fileName);
            return List.of();
        }
        MarkdownDocumentReaderConfig config = MarkdownDocumentReaderConfig.builder()
                .withHorizontalRuleCreateDocument(true)
                .withIncludeCodeBlock(false)
                .withIncludeBlockquote(false)
                .withAdditionalMetadata("filename", fileName)
                .build();
        MarkdownDocumentReader reader = new MarkdownDocumentReader(resource, config);
        List<Document> chunks = reader.get();
        log.debug("本地切片完成 file={}, chunks={}", fileName, chunks.size());
        return chunks;
    }
}
