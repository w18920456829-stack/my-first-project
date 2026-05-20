package com.ai.ailoveassistant.rag.local.index;

import org.springframework.ai.document.Document;
import org.springframework.util.DigestUtils;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 本地索引键工具：为切片生成稳定的业务键、文件 checksum、向量主键。
 */
public final class RagIndexKeyUtil {

    private RagIndexKeyUtil() {
    }

    /**
     * 切片业务键 = MD5(文件名 + 归一化正文)。
     * 同一 FAQ 段落重复跑索引时得到相同 key，配合台账实现幂等。
     */
    public static String computeIndexKey(String sourceFile, String content) {
        String normalized = normalizeContent(content);
        String raw = sourceFile + "\n" + normalized;
        return DigestUtils.md5DigestAsHex(raw.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 文件级 MD5，用于判断 md 是否被编辑过（与切片 key 粒度不同）。
     */
    public static String computeFileChecksum(byte[] fileBytes) {
        return DigestUtils.md5DigestAsHex(fileBytes);
    }

    /**
     * 由 indexKey 生成确定性 UUID，作为 pgvector 中 Document 的主键。
     * 使用 nameUUIDFromBytes 保证跨 JVM、跨重启 id 不变，避免重复插入。
     */
    public static String toVectorDocumentId(String indexKey) {
        return UUID.nameUUIDFromBytes(indexKey.getBytes(StandardCharsets.UTF_8)).toString();
    }

    public static String resolveSourceFile(Document document) {
        if (document.getMetadata() == null) {
            return "unknown";
        }
        Object filename = document.getMetadata().get("filename");
        return filename != null ? filename.toString() : "unknown";
    }

    /** 去掉首尾空白、折叠连续空白，减少「多一个空格」导致 indexKey 变化 */
    private static String normalizeContent(String content) {
        if (!StringUtils.hasText(content)) {
            return "";
        }
        return content.trim().replaceAll("\\s+", " ");
    }
}
