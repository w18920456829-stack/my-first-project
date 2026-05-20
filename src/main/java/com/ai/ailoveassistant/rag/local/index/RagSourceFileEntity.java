package com.ai.ailoveassistant.rag.local.index;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * 已索引 Markdown 源文件的校验和，用于检测文件变更并触发该文件的重新索引。
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "rag_source_file")
public class RagSourceFileEntity {

    @Id
    @Column(name = "file_name", nullable = false, length = 256)
    private String fileName;

    @Column(name = "content_checksum", nullable = false, length = 64)
    private String contentChecksum;

    @Column(name = "chunk_count", nullable = false)
    private int chunkCount;

    @Column(name = "indexed_at", nullable = false)
    private Instant indexedAt = Instant.now();

    public RagSourceFileEntity(String fileName, String contentChecksum, int chunkCount) {
        this.fileName = fileName;
        this.contentChecksum = contentChecksum;
        this.chunkCount = chunkCount;
        this.indexedAt = Instant.now();
    }
}
