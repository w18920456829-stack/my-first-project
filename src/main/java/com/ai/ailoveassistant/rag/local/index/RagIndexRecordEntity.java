package com.ai.ailoveassistant.rag.local.index;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * 知识库切片索引台账：记录已写入 pgvector 的切片，用于启动时幂等判断。
 * <p>
 * 与 Spring AI 的 {@code vector_store} 表配合：本表存业务键，向量表存 embedding。
 * </p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "rag_index_record", indexes = {
        @Index(name = "idx_rag_index_source_file", columnList = "source_file")
})
public class RagIndexRecordEntity {

    /** 切片唯一键（MD5(文件名+正文)），与 vector_store 中 Document.id 一一对应 */
    @Id
    @Column(name = "index_key", length = 64, nullable = false)
    private String indexKey;

    @Column(name = "source_file", nullable = false, length = 256)
    private String sourceFile;

    @Column(name = "vector_document_id", nullable = false, length = 36)
    private String vectorDocumentId;

    @Column(name = "content_length", nullable = false)
    private int contentLength;

    @Column(name = "indexed_at", nullable = false)
    private Instant indexedAt = Instant.now();

    public RagIndexRecordEntity(String indexKey, String sourceFile, String vectorDocumentId, int contentLength) {
        this.indexKey = indexKey;
        this.sourceFile = sourceFile;
        this.vectorDocumentId = vectorDocumentId;
        this.contentLength = contentLength;
        this.indexedAt = Instant.now();
    }
}
