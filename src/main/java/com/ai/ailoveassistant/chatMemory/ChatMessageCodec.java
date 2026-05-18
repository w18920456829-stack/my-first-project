package com.ai.ailoveassistant.chatMemory;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

/**
 * Spring AI {@link Message} 与持久化层字段之间的编解码工具。
 * <p>
 * 数据库与文件仓储均只存「消息类型 + 文本内容」两个字段；
 * 恢复时按 {@link MessageType} 重新构造对应的 Message 实现类。
 * </p>
 */
final class ChatMessageCodec {

    private ChatMessageCodec() {
        // 工具类，禁止实例化
    }

    /**
     * 提取消息类型枚举名，例如 USER、ASSISTANT、SYSTEM。
     */
    static String extractType(Message message) {
        return message.getMessageType().name();
    }

    /**
     * 提取消息正文；无文本时返回空字符串，避免 NPE。
     */
    static String extractContent(Message message) {
        return message.getText() != null ? message.getText() : "";
    }

    /**
     * 根据持久化的类型与正文还原 Spring AI Message。
     *
     * @param messageType 存库/存文件时的类型名（与 {@link MessageType#name()} 一致）
     * @param content     消息正文
     */
    static Message toMessage(String messageType, String content) {
        MessageType type = MessageType.valueOf(messageType);
        return switch (type) {
            case USER -> new UserMessage(content);
            case ASSISTANT -> new AssistantMessage(content);
            case SYSTEM -> new SystemMessage(content);
            // TOOL 等扩展类型当前按 USER 降级处理，避免反序列化失败
            default -> new UserMessage(content);
        };
    }
}
