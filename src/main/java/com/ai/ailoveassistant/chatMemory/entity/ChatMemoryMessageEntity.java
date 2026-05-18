package com.ai.ailoveassistant.chatMemory.entity;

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
 * 对话记忆表实体：一行对应一条消息。
 * <p>
 * 表名 {@code chat_memory_message}，由 Hibernate {@code ddl-auto=update} 自动建表/更新。
 * 同一 {@link #conversationId} 下按 {@link #messageIndex} 排序还原对话顺序。
 * </p>
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "chat_memory_message", indexes = {
        @Index(name = "idx_chat_memory_conversation", columnList = "conversation_id")
})
public class ChatMemoryMessageEntity {

    /** 自增主键 */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /**
     * 会话标识，与业务层 {@code chatId} 一致；
     * 调用 {@code .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))} 时传入。
     */
    @Column(name = "conversation_id", nullable = false, length = 128)
    private String conversationId;

    /** 同一会话内的消息顺序，从 0 递增 */
    @Column(name = "message_index", nullable = false)
    private Integer messageIndex;

    /** 消息类型：USER / ASSISTANT / SYSTEM 等 */
    @Column(name = "message_type", nullable = false, length = 32)
    private String messageType;

    /** 消息正文 */
    @Column(nullable = false, columnDefinition = "text")
    private String content;

    /** 写入时间 */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    public ChatMemoryMessageEntity(String conversationId, int messageIndex, String messageType, String content) {
        this.conversationId = conversationId;
        this.messageIndex = messageIndex;
        this.messageType = messageType;
        this.content = content;
        this.createdAt = Instant.now();
    }
}
