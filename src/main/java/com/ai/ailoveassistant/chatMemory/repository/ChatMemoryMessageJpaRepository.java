package com.ai.ailoveassistant.chatMemory.repository;

import com.ai.ailoveassistant.chatMemory.entity.ChatMemoryMessageEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

/**
 * 对话记忆表的 Spring Data JPA 接口，供 {@link com.ai.ailoveassistant.chatMemory.DatabaseChatMemoryRepository} 使用。
 */
public interface ChatMemoryMessageJpaRepository extends JpaRepository<ChatMemoryMessageEntity, Long> {

    /**
     * 按会话 ID 查询全部消息，按顺序升序。
     */
    List<ChatMemoryMessageEntity> findByConversationIdOrderByMessageIndexAsc(String conversationId);

    /**
     * 删除某会话下的所有消息（saveAll 覆盖写之前会先调用）。
     */
    void deleteByConversationId(String conversationId);

    /**
     * 列出所有存在过记录的会话 ID。
     */
    @Query("select distinct m.conversationId from ChatMemoryMessageEntity m")
    List<String> findDistinctConversationIds();
}
