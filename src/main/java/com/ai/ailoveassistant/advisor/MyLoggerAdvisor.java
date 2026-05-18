package com.ai.ailoveassistant.advisor;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClientMessageAggregator;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * 自定义日志 Advisor。
 * <p>
 * 在每次调用大模型前后打印 INFO 日志，仅输出本轮用户输入与 AI 回复的纯文本，
 * 便于排查问题，不记录完整 Prompt 结构。
 * </p>
 * <p>
 * 使用方式：在构建 {@link org.springframework.ai.chat.client.ChatClient} 时加入
 * {@code .defaultAdvisors(new MyLoggerAdvisor())} 或 {@code .defaultAdvisors(myLoggerAdvisor)}。
 * </p>
 */
@Slf4j
@Component
public class MyLoggerAdvisor implements BaseAdvisor {

    /**
     * Advisor 执行顺序，数值越小越先执行。
     * 日志类 Advisor 通常放在靠前位置，便于记录进入模型前的请求。
     */
    @Override
    public int getOrder() {
        return 0;
    }

    /**
     * 调用链「前置」处理：打印用户本轮输入。
     */
    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        log.info("AI Request: {}", extractUserText(request));
        return request;
    }

    /**
     * 调用链「后置」处理：打印模型本轮回复（同步 call 场景）。
     */
    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        log.info("AI Response: {}", extractResponseText(response));
        return response;
    }

    /**
     * 流式（stream）场景：分片返回后先聚合，再打印完整回复文本。
     * 若使用默认 {@link BaseAdvisor#adviseStream}，会对每个分片重复打日志，故在此单独处理。
     */
    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        ChatClientRequest processed = before(request, chain);
        Flux<ChatClientResponse> responseFlux = chain.nextStream(processed);
        return new ChatClientMessageAggregator()
                .aggregateChatClientResponse(responseFlux, aggregated ->
                        log.info("AI Response: {}", extractResponseText(aggregated)));
    }

    /**
     * 从请求中提取用户文本；优先取 {@link UserMessage}，否则回退到 Prompt 全文摘要。
     */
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

    /**
     * 从响应中提取 AI 回复文本；对空响应做防护，避免 NPE。
     */
    private static String extractResponseText(ChatClientResponse response) {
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
