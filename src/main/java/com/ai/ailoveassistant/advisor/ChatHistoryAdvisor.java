package com.ai.ailoveassistant.advisor;

import com.ai.ailoveassistant.service.ChatHistoryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientMessageAggregator;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

/**
 * 全量聊天历史 Advisor：每轮模型调用结束后，将用户原文 + 助手回复写入 {@code chat_message_history}。
 * <p>
 * 与 {@link org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor} 分工：
 * <ul>
 *   <li>Memory Advisor + {@code chat_memory_message}：滑动窗口，供模型上下文</li>
 *   <li>本类 + {@link ChatHistoryService}：append-only 全量历史，供 HTTP 查询</li>
 * </ul>
 * </p>
 * <p>
 * 为何重写 {@link #adviseCall} 而不是只用 {@code before}/{@code after}：
 * 需要在调用链入口固定「本轮用户原文」，并在 {@code nextCall} 完成后拿到完整助手回复再落库。
 * </p>
 */
@Slf4j
@Component
public class ChatHistoryAdvisor implements BaseAdvisor {

    private final ChatHistoryService chatHistoryService;

    public ChatHistoryAdvisor(ChatHistoryService chatHistoryService) {
        this.chatHistoryService = chatHistoryService;
    }

    /**
     * order 较大，在 Re2(10)、Memory 之后参与链式调用；
     * 本类包在外层，在 {@code nextCall} 前后完成「取原文 → 调模型 → 落库」。
     */
    @Override
    public int getOrder() {
        return 100;
    }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        return request;
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        return response;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        // 在 nextCall 之前捕获：conversationId、用户原文（见 resolveUserTextForHistory）
        String conversationId = resolveConversationId(request);
        String userText = resolveUserTextForHistory(request);

        ChatClientResponse response = chain.nextCall(request);

        persistRound(conversationId, userText, extractAssistantText(response));
        return response;
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        String conversationId = resolveConversationId(request);
        String userText = resolveUserTextForHistory(request);

        Flux<ChatClientResponse> flux = chain.nextStream(request);
        // 流式需先聚合 chunk，再与同步路径一样 appendRound
        return new ChatClientMessageAggregator()
                .aggregateChatClientResponse(flux, aggregated ->
                        persistRound(conversationId, userText, extractAssistantText(aggregated)));
    }

    /**
     * 写入一轮对话；异常只记日志不抛出，避免影响主对话流程。
     */
    private void persistRound(String conversationId, String userText, String assistantText) {
        if (conversationId == null || conversationId.isBlank()) {
            return;
        }
        if (userText.isBlank() && assistantText.isBlank()) {
            return;
        }
        try {
            chatHistoryService.appendRound(conversationId, userText, assistantText);
            log.debug("chat history saved, conversationId={}", conversationId);
        } catch (Exception e) {
            log.error("chat history save failed, conversationId={}", conversationId, e);
        }
    }

    /** 从 LoveApp 传入的 {@link ChatMemory#CONVERSATION_ID} 读取 chatId */
    private static String resolveConversationId(ChatClientRequest request) {
        if (request == null || request.context() == null) {
            return null;
        }
        Object id = request.context().get(ChatMemory.CONVERSATION_ID);
        return id instanceof String s ? s : null;
    }

    /**
     * 全量历史只存用户原文。
     * <p>
     * {@link ReReadingAdvisor} 会把 Prompt 改成 Re2 长文本，同时把原文放在
     * {@link ReReadingAdvisor#RE2_INPUT_QUERY_KEY}；此处优先读 context，避免落库成 Re2 稿。
     * </p>
     */
    private static String resolveUserTextForHistory(ChatClientRequest request) {
        if (request != null && request.context() != null) {
            Object original = request.context().get(ReReadingAdvisor.RE2_INPUT_QUERY_KEY);
            if (original instanceof String s && StringUtils.hasText(s)) {
                return s.trim();
            }
        }
        return extractUserText(request);
    }

    private static String extractUserText(ChatClientRequest request) {
        if (request == null || request.prompt() == null) {
            return "";
        }
        UserMessage userMessage = request.prompt().getUserMessage();
        if (userMessage != null && userMessage.getText() != null) {
            return userMessage.getText();
        }
        return request.prompt().getContents();
    }

    private static String extractAssistantText(ChatClientResponse response) {
        if (response == null
                || response.chatResponse() == null
                || response.chatResponse().getResult() == null
                || response.chatResponse().getResult().getOutput() == null) {
            return "";
        }
        String text = response.chatResponse().getResult().getOutput().getText();
        return text != null ? text : "";
    }
}
