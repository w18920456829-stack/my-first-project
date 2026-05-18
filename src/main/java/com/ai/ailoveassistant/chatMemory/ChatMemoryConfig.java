package com.ai.ailoveassistant.chatMemory;

import com.ai.ailoveassistant.chatMemory.repository.ChatMemoryMessageJpaRepository;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 对话记忆模块的 Spring 配置类。
 * <p>
 * 根据 {@link ChatMemoryProperties#getType()} 注册不同的 {@link ChatMemoryRepository} 实现，
 * 并统一包装为带滑动窗口的 {@link ChatMemory}，供 {@link com.ai.ailoveassistant.app.LoveApp} 注入使用。
 * </p>
 *
 * <pre>
 * MessageChatMemoryAdvisor → MessageWindowChatMemory → ChatMemoryRepository（三选一）
 * </pre>
 * <p>
 * 全量聊天历史（{@code chat_message_history}）在 {@code chathistory} + {@code service} 包，
 * 由 {@link com.ai.ailoveassistant.advisor.ChatHistoryAdvisor} 写入，与本配置无关。
 * </p>
 */
@Configuration
@EnableConfigurationProperties(ChatMemoryProperties.class)
public class ChatMemoryConfig {

    /**
     * 纯内存仓储：开发调试最快，应用重启后历史清空。
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.chat-memory", name = "type", havingValue = "memory")
    ChatMemoryRepository inMemoryChatMemoryRepository() {
        return new InMemoryChatMemoryRepository();
    }

    /**
     * 文件仓储：每个会话一个 JSON 文件，适合单机部署、无需数据库的场景。
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.chat-memory", name = "type", havingValue = "file")
    ChatMemoryRepository fileBasedChatMemoryRepository(ChatMemoryProperties properties) {
        return new FileBasedChatMemoryRepository(properties.getFileDir());
    }

    /**
     * 数据库仓储：默认方案，历史写入 PostgreSQL，适合生产与多实例（需共享库）。
     */
    @Bean
    @ConditionalOnProperty(prefix = "app.chat-memory", name = "type", havingValue = "database", matchIfMissing = true)
    ChatMemoryRepository databaseChatMemoryRepository(ChatMemoryMessageJpaRepository jpaRepository) {
        return new DatabaseChatMemoryRepository(jpaRepository);
    }

    /**
     * 对外暴露的 ChatMemory Bean：在仓储之上增加「最多保留 N 条」的窗口逻辑。
     */
    @Bean
    ChatMemory chatMemory(ChatMemoryRepository chatMemoryRepository, ChatMemoryProperties properties) {
        return MessageWindowChatMemory.builder()
                .chatMemoryRepository(chatMemoryRepository)
                .maxMessages(properties.getMaxMessages())
                .build();
    }
}
