package com.ai.ailoveassistant.chatMemory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * 基于本地 JSON 文件的 {@link ChatMemoryRepository} 实现。
 * <p>
 * 目录结构：{@code {fileDir}/{conversationId}.json}，文件内容为消息数组。
 * 适合本地开发或单机部署；多机部署需共享文件系统，否则各节点记忆不一致。
 * </p>
 */
@Slf4j
public class FileBasedChatMemoryRepository implements ChatMemoryRepository {

    private static final TypeReference<List<StoredMessage>> MESSAGE_LIST_TYPE = new TypeReference<>() {};

    /** 会话 JSON 文件存放根目录 */
    private final Path baseDir;

    private final ObjectMapper objectMapper;

    /**
     * @param dir 根目录路径，不存在时会自动创建
     */
    public FileBasedChatMemoryRepository(String dir) {
        this.baseDir = Path.of(dir);
        this.objectMapper = new ObjectMapper();
        try {
            Files.createDirectories(baseDir);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建对话记忆目录: " + dir, e);
        }
    }

    @Override
    public List<String> findConversationIds() {
        if (!Files.exists(baseDir)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.list(baseDir)) {
            return paths
                    .filter(path -> path.toString().endsWith(".json"))
                    .map(path -> path.getFileName().toString().replace(".json", ""))
                    .toList();
        } catch (IOException e) {
            log.error("读取会话列表失败", e);
            return List.of();
        }
    }

    @Override
    public List<Message> findByConversationId(String conversationId) {
        Path file = conversationFile(conversationId);
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<StoredMessage> stored = objectMapper.readValue(file.toFile(), MESSAGE_LIST_TYPE);
            return stored.stream()
                    .map(s -> ChatMessageCodec.toMessage(s.messageType(), s.content()))
                    .toList();
        } catch (IOException e) {
            log.error("读取会话文件失败: {}", file, e);
            return List.of();
        }
    }

    /**
     * 将当前窗口内的消息整文件覆盖写入（非追加单条）。
     */
    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        Path file = conversationFile(conversationId);
        try {
            List<StoredMessage> stored = new ArrayList<>();
            if (messages != null) {
                for (Message message : messages) {
                    stored.add(new StoredMessage(
                            ChatMessageCodec.extractType(message),
                            ChatMessageCodec.extractContent(message)
                    ));
                }
            }
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(file.toFile(), stored);
        } catch (IOException e) {
            log.error("保存会话文件失败: {}", file, e);
        }
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        try {
            Files.deleteIfExists(conversationFile(conversationId));
        } catch (IOException e) {
            log.error("删除会话文件失败: {}", conversationId, e);
        }
    }

    /** 会话 ID 到文件路径：{baseDir}/{conversationId}.json */
    private Path conversationFile(String conversationId) {
        return baseDir.resolve(conversationId + ".json");
    }

    /**
     * 写入 JSON 文件的轻量结构，与 {@link ChatMessageCodec} 字段对应。
     */
    private record StoredMessage(String messageType, String content) {
    }
}
