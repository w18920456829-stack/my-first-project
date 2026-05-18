package com.ai.ailoveassistant.app;

import com.ai.ailoveassistant.advisor.ChatHistoryAdvisor;
import com.ai.ailoveassistant.advisor.MyLoggerAdvisor;
import com.ai.ailoveassistant.advisor.ReReadingAdvisor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 恋爱助手核心应用类：封装与通义千问的对话能力。
 * <p>
 * 提供两种调用方式：
 * <ul>
 *   <li>{@link #doChat} — 普通多轮对话，返回纯文本</li>
 *   <li>{@link #doChatWithReport} — 结构化输出，返回 {@link LoveReport}（JSON → Java 对象）</li>
 * </ul>
 * <p>
 * 多轮记忆由 {@link com.ai.ailoveassistant.chatMemory.ChatMemoryConfig} 配置，
 * 详见项目文档 {@code docs/chat-memory.md}。
 * </p>
 */
@Component
@Slf4j
public class LoveApp {

    private final ChatClient chatClient;

    /**
     * 默认系统提示词：定义「恋爱心理专家」角色与对话引导方式。
     */
    private static final String SYSTEM_PROMPT = """
            请你扮演深耕恋爱心理领域的专家。开场向用户表明身份，告知用户可倾诉恋爱难题。
            围绕单身、恋爱、已婚三种状态提问：单身状态询问社交圈拓展及追求心仪对象的困扰；
            恋爱状态询问沟通、习惯差异引发的矛盾；已婚状态询问家庭责任与亲属关系处理的问题。
            引导用户详述事情经过、对方反应及自身想法，以便给出专属解决方案。
            """;

    /**
     * 结构化报告模式的额外说明（配合 {@link #doChatWithReport} 的 {@code .entity()} 使用）。
     */
    private static final String REPORT_FORMAT_PROMPT = """
            除正常回复外，你必须额外输出一份恋爱分析报告，且仅通过结构化字段表达（由框架解析为 JSON）：
            - title：报告标题，可使用「会话-{chatId}的恋爱报告」这类表述；
            - suggestions：3～5 条具体、可执行的建议，字符串列表。
            """;

    public LoveApp(ChatModel dashscopeChatModel,
                   ChatMemory chatMemory,
                   MyLoggerAdvisor myLoggerAdvisor,
                   ReReadingAdvisor reReadingAdvisor,
                   ChatHistoryAdvisor chatHistoryAdvisor) {
        // 构建 ChatClient：统一默认系统词 + Advisor 链
        // 对话记忆由 ChatMemoryConfig 注入（滑动窗口，见 app.chat-memory）
        // ChatHistoryAdvisor：全量 append-only 历史，供 /chat/history 查询
        // 顺序：MyLogger(0) → ReReading(10) → Memory → 模型 → ChatHistory(100) 落库
        this.chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultSystem(SYSTEM_PROMPT)
                .defaultAdvisors(
                        myLoggerAdvisor,
                        reReadingAdvisor,
                        MessageChatMemoryAdvisor.builder(chatMemory).build(),
                        chatHistoryAdvisor
                )
                .build();
    }

    /**
     * 多轮对话（纯文本）。
     *
     * @param chatId  会话 ID，同一 ID 共享记忆；不同用户/会话请使用不同 ID
     * @param message 用户本轮输入
     * @return 模型回复文本
     */
    public String doChat(String chatId, String message) {
        String content = chatClient.prompt()
                .user(message)
                // 告知 MessageChatMemoryAdvisor：读写哪一段对话历史
                .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
                .call()
                .content();
        log.info("chatId={}, response={}", chatId, content);
        return content;
    }

    /**
     * 多轮对话 + 结构化恋爱报告（Spring AI {@code .entity()} 内部使用 BeanOutputConverter）。
     *
     * @param message 用户本轮输入
     * @param chatId  会话 ID，与 {@link #doChat} 相同规则
     * @return 解析后的恋爱报告对象
     */
    public LoveReport doChatWithReport(String message, String chatId) {
        String reportSystem = SYSTEM_PROMPT + REPORT_FORMAT_PROMPT.replace("{chatId}", chatId);

        LoveReport loveReport = chatClient.prompt()
                // 本轮覆盖/补充系统说明，强调 JSON 结构化字段（title、suggestions）
                .system(reportSystem)
                .user(message)
                .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
                .call()
                .entity(LoveReport.class);

        log.info("chatId={}, loveReport={}", chatId, loveReport);
        return loveReport;
    }

    /**
     * 恋爱分析报告（结构化输出目标类型）。
     * <p>
     * 字段名需与模型 JSON 输出一致，便于 {@code .entity(LoveReport.class)} 反序列化。
     */
    public record LoveReport(String title, List<String> suggestions) {
    }
}
