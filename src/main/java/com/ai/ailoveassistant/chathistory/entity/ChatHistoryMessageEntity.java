package com.ai.ailoveassistant.chathistory.entity;

import com.ai.ailoveassistant.chatMemory.entity.ChatMemoryMessageEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * 全量对话历史表 {@code chat_message_history} 的 JPA 实体（append-only）。
 * <p>
 * 与滑动窗口表 {@link ChatMemoryMessageEntity} 分工：
 * <ul>
 *   <li>窗口表：给模型当上下文，条数有上限，保存时可能先删后插</li>
 *   <li>本表：给用户/运营查完整记录，只 INSERT，不按窗口裁剪</li>
 * </ul>
 * 每轮对话通常产生 2 行：一条 USER、一条 ASSISTANT。
 * </p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "chat_message_history", indexes = {
        @Index(name = "idx_chat_history_conversation", columnList = "conversation_id"),
        @Index(name = "idx_chat_history_conversation_id", columnList = "conversation_id, id")
})
public class ChatHistoryMessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 业务会话 ID，与 {@link org.springframework.ai.chat.memory.ChatMemory#CONVERSATION_ID} 一致 */
    @Column(name = "conversation_id", nullable = false, length = 128)
    private String conversationId;

    /** 消息角色：USER / ASSISTANT（全量历史一般不含 SYSTEM） */
    @Column(name = "message_type", nullable = false, length = 32)
    private String messageType;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public ChatHistoryMessageEntity(String conversationId, String messageType, String content) {
        this.conversationId = conversationId;
        this.messageType = messageType;
        this.content = content;
        this.createdAt = Instant.now();
    }
}
