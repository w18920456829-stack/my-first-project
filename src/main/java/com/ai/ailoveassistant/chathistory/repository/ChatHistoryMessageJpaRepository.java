package com.ai.ailoveassistant.chathistory.repository;

import com.ai.ailoveassistant.chathistory.entity.ChatHistoryMessageEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

/**
 * 全量历史表 {@code chat_message_history} 的 Spring Data JPA 接口。
 * <p>
 * 仅负责数据访问；业务编排见 {@link com.ai.ailoveassistant.service.ChatHistoryService}。
 * </p>
 */
public interface ChatHistoryMessageJpaRepository extends JpaRepository<ChatHistoryMessageEntity, Long> {

    /**
     * 按主键倒序取最近 N 条（id 越大越新）。
     * Service 层会 {@code reversed()} 转为时间正序再返回 API。
     */
    List<ChatHistoryMessageEntity> findByConversationIdOrderByIdDesc(String conversationId, Pageable pageable);

    long countByConversationId(String conversationId);

    @Query("select distinct h.conversationId from ChatHistoryMessageEntity h order by h.conversationId")
    List<String> findDistinctConversationIds();

    /** 管理端「清空会话」用；正常对话流程不会调用 */
    void deleteByConversationId(String conversationId);
}
