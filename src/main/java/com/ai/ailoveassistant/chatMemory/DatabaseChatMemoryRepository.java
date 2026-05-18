package com.ai.ailoveassistant.chatMemory;

import com.ai.ailoveassistant.chatMemory.entity.ChatMemoryMessageEntity;
import com.ai.ailoveassistant.chatMemory.repository.ChatMemoryMessageJpaRepository;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 PostgreSQL + JPA 的 {@link ChatMemoryRepository} 实现。
 * <p>
 * 持久化策略：每次 {@link #saveAll} 先按 conversationId 删除旧记录，再批量插入当前窗口内的全部消息
 * （与 Spring AI {@link org.springframework.ai.chat.memory.MessageWindowChatMemory} 的保存方式一致）。
 * </p>
 * <p>
 * 由 {@link ChatMemoryConfig#databaseChatMemoryRepository} 注册为 Bean，勿加 {@code @Repository}，避免与配置类重复注册。
 * </p>
 */
public class DatabaseChatMemoryRepository implements ChatMemoryRepository {

    private final ChatMemoryMessageJpaRepository jpaRepository;

    public DatabaseChatMemoryRepository(ChatMemoryMessageJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    /**
     * 查询所有出现过消息的会话 ID（去重）。
     */
    @Override
    @Transactional(readOnly = true)
    public List<String> findConversationIds() {
        return jpaRepository.findDistinctConversationIds();
    }

    /**
     * 按会话 ID 读取消息列表，按 messageIndex 升序排列。
     */
    @Override
    @Transactional(readOnly = true)
    public List<Message> findByConversationId(String conversationId) {
        return jpaRepository.findByConversationIdOrderByMessageIndexAsc(conversationId).stream()
                .map(entity -> ChatMessageCodec.toMessage(entity.getMessageType(), entity.getContent()))
                .toList();
    }

    /**
     * 全量覆盖保存某会话的消息（先删后插）。
     */
    @Override
    @Transactional
    public void saveAll(String conversationId, List<Message> messages) {
        jpaRepository.deleteByConversationId(conversationId);
        if (messages == null || messages.isEmpty()) {
            return;
        }
        List<ChatMemoryMessageEntity> entities = new ArrayList<>(messages.size());
        for (int i = 0; i < messages.size(); i++) {
            Message message = messages.get(i);
            entities.add(new ChatMemoryMessageEntity(
                    conversationId,
                    i,
                    ChatMessageCodec.extractType(message),
                    ChatMessageCodec.extractContent(message)
            ));
        }
        jpaRepository.saveAll(entities);
    }

    /**
     * 删除指定会话的全部记忆（用于「清空对话」等能力扩展）。
     */
    @Override
    @Transactional
    public void deleteByConversationId(String conversationId) {
        jpaRepository.deleteByConversationId(conversationId);
    }
}
