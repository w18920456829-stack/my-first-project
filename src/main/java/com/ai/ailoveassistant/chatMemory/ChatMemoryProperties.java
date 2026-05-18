package com.ai.ailoveassistant.chatMemory;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 对话记忆模块的配置项，绑定 {@code application.yaml} 中的 {@code app.chat-memory} 节点。
 * <p>
 * 由 {@link ChatMemoryConfig} 读取并用于创建 {@link org.springframework.ai.chat.memory.ChatMemoryRepository}。
 * </p>
 *
 * @see ChatMemoryConfig
 */
@Data
@ConfigurationProperties(prefix = "app.chat-memory")
public class ChatMemoryProperties {

    /**
     * 持久化实现类型：
     * <ul>
     *   <li>{@code memory} — 仅进程内存，重启丢失</li>
     *   <li>{@code file} — 本地 JSON 文件</li>
     *   <li>{@code database} — PostgreSQL（默认）</li>
     * </ul>
     */
    private String type = "database";

    /**
     * {@code type=file} 时生效：会话 JSON 文件的根目录。
     * 每个 conversationId 对应一个 {@code {conversationId}.json} 文件。
     */
    private String fileDir = "./data/chat-memory";

    /**
     * 滑动窗口保留的最大消息条数，传给 {@link org.springframework.ai.chat.memory.MessageWindowChatMemory}。
     * 超出后最旧的消息会被丢弃（系统消息通常会被保留，由 Spring AI 内部策略决定）。
     */
    private int maxMessages = 10;
}
