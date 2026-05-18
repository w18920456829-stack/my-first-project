package com.ai.ailoveassistant.chathistory.dto;

import java.time.Instant;

/**
 * 聊天历史 API 的单条返回结构（与数据库实体解耦，避免把 JPA 实体直接暴露给前端）。
 *
 * @param id          主键，越大表示消息越新
 * @param messageType USER / ASSISTANT
 * @param content     消息正文（USER 行为用户原文，非 Re2 改写稿）
 * @param createdAt   入库时间
 */
public record ChatHistoryItemVO(
        Long id,
        String messageType,
        String content,
        Instant createdAt
) {
}
