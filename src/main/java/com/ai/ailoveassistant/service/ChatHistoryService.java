package com.ai.ailoveassistant.service;

import com.ai.ailoveassistant.chathistory.dto.ChatHistoryItemVO;
import com.ai.ailoveassistant.chathistory.entity.ChatHistoryMessageEntity;
import com.ai.ailoveassistant.chathistory.repository.ChatHistoryMessageJpaRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * 全量聊天历史的业务服务层。
 * <p>
 * 职责：对 {@code chat_message_history} 做 append-only 写入与分页查询。
 * 写入入口主要是 {@link com.ai.ailoveassistant.advisor.ChatHistoryAdvisor}；
 * 查询入口是 {@link com.ai.ailoveassistant.controller.ChatHistoryController}。
 * </p>
 * <p>
 * 与 {@code chatMemory} 包中的滑动窗口记忆无关，请勿混用两张表。
 * </p>
 */
@Service
public class ChatHistoryService {

    /** 单次查询最多返回条数，防止误传超大 limit */
    private static final int MAX_QUERY_LIMIT = 500;

    private final ChatHistoryMessageJpaRepository historyRepository;

    public ChatHistoryService(ChatHistoryMessageJpaRepository historyRepository) {
        this.historyRepository = historyRepository;
    }

    /**
     * 追加单条消息（只 INSERT，不更新、不删除旧行）。
     *
     * @param conversationId 会话 ID，对应业务 chatId
     * @param messageType    USER / ASSISTANT
     * @param content        正文；空则跳过
     */
    @Transactional
    public void append(String conversationId, String messageType, String content) {
        if (!StringUtils.hasText(conversationId) || !StringUtils.hasText(content)) {
            return;
        }
        historyRepository.save(new ChatHistoryMessageEntity(
                conversationId,
                messageType,
                content.trim()
        ));
    }

    /**
     * 追加一轮完整对话：先 USER 后 ASSISTANT，共两行。
     * <p>
     * Advisor 每轮只应调用一次，避免同一用户输入落库两次。
     * </p>
     */
    @Transactional
    public void appendRound(String conversationId, String userContent, String assistantContent) {
        append(conversationId, "USER", userContent);
        append(conversationId, "ASSISTANT", assistantContent);
    }

    /**
     * 查询某会话最近 {@code limit} 条，按时间从早到晚排列（便于前端直接渲染聊天气泡）。
     * <p>
     * 实现：DB 按 id 倒序取 N 条，再在内存中 reverse。
     * </p>
     */
    @Transactional(readOnly = true)
    public List<ChatHistoryItemVO> listRecent(String conversationId, int limit) {
        if (!StringUtils.hasText(conversationId) || limit <= 0) {
            return Collections.emptyList();
        }
        int size = Math.min(limit, MAX_QUERY_LIMIT);
        List<ChatHistoryMessageEntity> desc = historyRepository.findByConversationIdOrderByIdDesc(
                conversationId,
                PageRequest.of(0, size)
        );
        return desc.reversed().stream()
                .map(e -> new ChatHistoryItemVO(
                        e.getId(),
                        e.getMessageType(),
                        e.getContent(),
                        e.getCreatedAt()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public long count(String conversationId) {
        if (!StringUtils.hasText(conversationId)) {
            return 0;
        }
        return historyRepository.countByConversationId(conversationId);
    }

    @Transactional(readOnly = true)
    public List<String> listConversationIds() {
        return historyRepository.findDistinctConversationIds();
    }

    /** 清空某会话全部历史（管理接口）；不影响窗口记忆表 */
    @Transactional
    public void clear(String conversationId) {
        if (!StringUtils.hasText(conversationId)) {
            return;
        }
        historyRepository.deleteByConversationId(conversationId);
    }
}
