package com.ai.ailoveassistant.rag.local.index;

import com.ai.ailoveassistant.rag.local.LocalDocumentLoader;
import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 本地知识库<b>索引（写）</b>编排：Markdown → 切片 → 向量化 → pgvector。
 * <p>
 * 与对话时的<b>检索（读）</b>分离：读路径由 {@link org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor}
 * 或 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor} 完成。
 * </p>
 * <p>
 * 双表台账设计：
 * <ul>
 *   <li>{@code rag_source_file}：文件级 checksum，判断整文件是否要重索引</li>
 *   <li>{@code rag_index_record}：切片级 indexKey，判断单片是否已向量化，避免重复 embedding</li>
 * </ul>
 * 向量正文在 Spring AI 的 {@code vector_store} 表。
 * </p>
 */
@Slf4j
@Service
@ConditionalOnProperty(prefix = "app.rag.local", name = "enabled", havingValue = "true", matchIfMissing = true)
public class KnowledgeIndexService {

    private final LocalRagProperties ragProperties;
    private final LocalDocumentLoader documentLoader;
    private final VectorStore vectorStore;
    private final JdbcTemplate jdbcTemplate;
    private final RagIndexRecordJpaRepository indexRecordRepository;
    private final RagSourceFileJpaRepository sourceFileRepository;
    private final ResourcePatternResolver resourcePatternResolver;

    public KnowledgeIndexService(LocalRagProperties ragProperties,
                                 LocalDocumentLoader documentLoader,
                                 VectorStore vectorStore,
                                 JdbcTemplate jdbcTemplate,
                                 RagIndexRecordJpaRepository indexRecordRepository,
                                 RagSourceFileJpaRepository sourceFileRepository,
                                 ResourcePatternResolver resourcePatternResolver) {
        this.ragProperties = ragProperties;
        this.documentLoader = documentLoader;
        this.vectorStore = vectorStore;
        this.jdbcTemplate = jdbcTemplate;
        this.indexRecordRepository = indexRecordRepository;
        this.sourceFileRepository = sourceFileRepository;
        this.resourcePatternResolver = resourcePatternResolver;
    }

    /**
     * 全量索引入口：扫描 {@code markdown-location} 下每个文件，按文件幂等写入。
     */
    public IndexResult indexKnowledgeBase() {
        assertPgVectorReady();

        if (ragProperties.isForceReindex()) {
            log.warn("app.rag.local.force-reindex=true，将清空向量表与索引台账后重建");
            clearVectorStoreAndManifest();
        }

        int filesProcessed = 0;
        int chunksIndexed = 0;
        int chunksSkipped = 0;

        try {
            Resource[] resources = resourcePatternResolver.getResources(ragProperties.getMarkdownLocation());
            if (resources.length == 0) {
                log.warn("知识库索引：未找到 Markdown，pattern={}", ragProperties.getMarkdownLocation());
                return new IndexResult(0, 0, 0, true, "no markdown resources");
            }

            for (Resource resource : resources) {
                String fileName = resource.getFilename();
                if (!StringUtils.hasText(fileName)) {
                    continue;
                }
                FileIndexResult fileResult = indexSingleFile(resource, fileName);
                filesProcessed++;
                chunksIndexed += fileResult.indexed();
                chunksSkipped += fileResult.skipped();
            }
        } catch (IOException e) {
            throw new IllegalStateException("扫描 Markdown 资源失败: " + ragProperties.getMarkdownLocation(), e);
        }

        long manifestTotal = indexRecordRepository.count();
        log.info("知识库索引完成：处理文件 {} 个，新写入切片 {} 个，跳过 {} 个，台账共 {} 条",
                filesProcessed, chunksIndexed, chunksSkipped, manifestTotal);

        return new IndexResult(filesProcessed, chunksIndexed, chunksSkipped, true, "ok");
    }

    /**
     * 单文件索引：checksum 短路 → 变更则删旧向量 → 切片 → 过滤已存在 → 批量 embedding。
     */
    @Transactional
    protected FileIndexResult indexSingleFile(Resource resource, String fileName) throws IOException {
        byte[] bytes = readAllBytes(resource);
        if (bytes.length == 0) {
            log.warn("跳过空文件: {}", fileName);
            return new FileIndexResult(0, 0);
        }

        // 文件级指纹：内容未变则整文件跳过，避免重复调用 DashScope embedding（计费）
        String checksum = RagIndexKeyUtil.computeFileChecksum(bytes);
        var existing = sourceFileRepository.findById(fileName);

        if (existing.isPresent() && checksum.equals(existing.get().getContentChecksum())
                && !ragProperties.isForceReindex()) {
            int manifestCount = indexRecordRepository.findBySourceFile(fileName).size();
            log.info("知识库索引：文件未变更，跳过 file={}, 台账切片数={}", fileName, manifestCount);
            // skipped 返回台账条数仅用于统计日志，不代表本次新跳过的 embedding 次数
            return new FileIndexResult(0, manifestCount);
        }

        // 内容变更：必须先删 vector_store 中该文件的旧切片，否则会产生冗余向量（相同 FAQ 多版本并存）
        if (existing.isPresent() && !checksum.equals(existing.get().getContentChecksum())) {
            log.info("知识库索引：检测到文件变更，将重新索引 file={}", fileName);
            removeIndexedChunksForFile(fileName);
        }

        List<Document> chunks = documentLoader.loadMarkdownsFromResource(resource, fileName);
        if (chunks.isEmpty()) {
            log.warn("知识库索引：文件切分为 0 片 file={}", fileName);
            return new FileIndexResult(0, 0);
        }

        List<Document> prepared = prepareDocuments(chunks, fileName);
        // 同文件内也可能有部分新切片、部分已在台账（例如 force-reindex 清空向量但未清台账的异常恢复场景）
        List<Document> toAdd = filterNotYetIndexed(prepared);

        int skipped = prepared.size() - toAdd.size();
        if (!toAdd.isEmpty()) {
            addInBatches(toAdd);
            saveManifest(toAdd, fileName);
        }

        sourceFileRepository.save(new RagSourceFileEntity(fileName, checksum, prepared.size()));
        log.info("知识库索引：file={}, 切片总数={}, 新写入={}, 跳过={}",
                fileName, prepared.size(), toAdd.size(), skipped);

        return new FileIndexResult(toAdd.size(), skipped);
    }

    /**
     * 为每个切片补充业务元数据，并生成写入 pgvector 的主键 id。
     */
    private List<Document> prepareDocuments(List<Document> chunks, String fileName) {
        List<Document> result = new ArrayList<>(chunks.size());
        for (Document chunk : chunks) {
            String text = chunk.getText();
            if (!StringUtils.hasText(text)) {
                continue;
            }
            // indexKey = hash(文件名 + 正文)，同内容重复索引得到相同键
            String indexKey = RagIndexKeyUtil.computeIndexKey(fileName, text);
            // 确定性 UUID：相同 indexKey 永远映射到同一 vector_store.id，便于 upsert 语义
            String vectorId = RagIndexKeyUtil.toVectorDocumentId(indexKey);

            Map<String, Object> metadata = new java.util.HashMap<>(chunk.getMetadata());
            metadata.put("filename", fileName);
            metadata.put("index_key", indexKey);

            result.add(Document.builder()
                    .id(vectorId)
                    .text(text)
                    .metadata(metadata)
                    .build());
        }
        return result;
    }

    /**
     * 批量查询台账，过滤掉 indexKey 已存在的切片（幂等核心）。
     */
    private List<Document> filterNotYetIndexed(List<Document> prepared) {
        Set<String> keys = prepared.stream()
                .map(d -> d.getMetadata().get("index_key").toString())
                .collect(Collectors.toSet());

        Set<String> existing = indexRecordRepository.findByIndexKeyIn(keys).stream()
                .map(RagIndexRecordEntity::getIndexKey)
                .collect(Collectors.toSet());

        return prepared.stream()
                .filter(d -> !existing.contains(d.getMetadata().get("index_key").toString()))
                .toList();
    }

    /**
     * 分批调用 vectorStore.add：内部会对每片文本调 embedding API，批大小可配置以平衡超时与吞吐。
     */
    private void addInBatches(List<Document> documents) {
        int batchSize = Math.max(1, ragProperties.getIndexBatchSize());
        for (int i = 0; i < documents.size(); i += batchSize) {
            int end = Math.min(i + batchSize, documents.size());
            List<Document> batch = documents.subList(i, end);
            try {
                vectorStore.add(batch);
                log.debug("向量库批量写入成功：{} ~ {}，共 {} 条", i, end - 1, batch.size());
            } catch (Exception e) {
                throw new IllegalStateException("向量写入失败，batch=" + i + "-" + (end - 1), e);
            }
        }
    }

    /** 向量写入成功后写入台账，与 vector_store 行一一对应 */
    private void saveManifest(List<Document> documents, String fileName) {
        List<RagIndexRecordEntity> records = documents.stream()
                .map(d -> new RagIndexRecordEntity(
                        d.getMetadata().get("index_key").toString(),
                        fileName,
                        d.getId(),
                        d.getText().length()))
                .toList();
        indexRecordRepository.saveAll(records);
    }

    /** 删除某文件在 vector_store 与 rag_index_record 中的全部切片 */
    @Transactional
    protected void removeIndexedChunksForFile(String fileName) {
        List<RagIndexRecordEntity> records = indexRecordRepository.findBySourceFile(fileName);
        if (records.isEmpty()) {
            return;
        }
        List<String> ids = records.stream()
                .map(RagIndexRecordEntity::getVectorDocumentId)
                .toList();
        vectorStore.delete(ids);
        indexRecordRepository.deleteBySourceFile(fileName);
        log.info("已删除文件 {} 的旧向量切片 {} 条", fileName, ids.size());
    }

    /** force-reindex：台账 + 源文件表 + 向量表一并清空 */
    @Transactional
    protected void clearVectorStoreAndManifest() {
        indexRecordRepository.deleteAll();
        sourceFileRepository.deleteAll();
        jdbcTemplate.execute("TRUNCATE TABLE vector_store");
        log.info("已清空 vector_store 与 rag 索引台账");
    }

    private void assertPgVectorReady() {
        Integer ext = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM pg_extension WHERE extname = 'vector'",
                Integer.class);
        if (ext == null || ext == 0) {
            throw new IllegalStateException(
                    "PostgreSQL 未安装 pgvector 扩展，请在库中执行: CREATE EXTENSION IF NOT EXISTS vector;");
        }
    }

    private static byte[] readAllBytes(Resource resource) throws IOException {
        try (InputStream in = resource.getInputStream()) {
            return in.readAllBytes();
        }
    }

    public record IndexResult(int filesProcessed, int chunksIndexed, int chunksSkipped,
                              boolean success, String message) {
    }

    private record FileIndexResult(int indexed, int skipped) {
    }
}
