package com.ai.ailoveassistant.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

/**
 * Re2（Re-Reading）Advisor：在调用模型前改写用户问题，引导模型「再读一遍题目」。
 * <p>
 * 思路来自 Re-Reading 技巧：把原问题重复呈现一次，常有助于提升推理类问题的表现。
 * 仅在 {@link #before} 中修改请求，不改动模型返回内容。
 * </p>
 * <p>
 * 同步 {@code call()} 与流式 {@code stream()} 均使用 {@link BaseAdvisor} 默认链路：
 * {@code before → chain.next → after}，因此无需单独重写 {@code adviseStream}。
 * </p>
 */
@Component
public class ReReadingAdvisor implements BaseAdvisor {

    /**
     * 写入 {@link ChatClientRequest#context()} 的键：保存用户原始输入，供落库等场景使用。
     * Prompt 中的 UserMessage 会被改写为 Re2 格式，但历史表应只存原文。
     */
    public static final String RE2_INPUT_QUERY_KEY = "re2_input_query";

    /**
     * 执行顺序：数值越小越先执行。
     * 设为 10，通常晚于日志 Advisor（0），先记原始输入再改写问题。
     */
    @Override
    public int getOrder() {
        return 10;
    }

    /**
     * 请求发出前：将用户原问题包装为 Re2 格式再交给后续 Advisor / 模型。
     */
    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        String originalQuery = extractUserText(request);
        if (originalQuery.isBlank()) {
            return request;
        }

        // 保留原问题到 context，便于其他 Advisor 或观测使用
        String re2UserText = """
                %s
                Read the question again: %s
                """.formatted(originalQuery, originalQuery);

        // augmentUserMessage 会替换当前轮 UserMessage 文本
        Prompt augmentedPrompt = request.prompt().augmentUserMessage(re2UserText);
        return request.mutate()
                .context(RE2_INPUT_QUERY_KEY, originalQuery)
                .prompt(augmentedPrompt)
                .build();
    }

    /**
     * 响应返回后：本 Advisor 不修改回复，原样透传。
     */
    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        return response;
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
}
