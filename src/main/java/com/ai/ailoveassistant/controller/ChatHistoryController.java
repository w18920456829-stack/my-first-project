package com.ai.ailoveassistant.controller;

import com.ai.ailoveassistant.chathistory.dto.ChatHistoryItemVO;
import com.ai.ailoveassistant.common.BaseResponse;
import com.ai.ailoveassistant.common.ResultUtils;
import com.ai.ailoveassistant.service.ChatHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 全量聊天历史的 HTTP 接口（只读为主 + 管理端清空）。
 * <p>
 * 实际路径带全局前缀：{@code /api/chat/history}（见 {@code spring.servlet.context-path}）。
 * 数据来自 {@code chat_message_history}，与滑动窗口表 {@code chat_memory_message} 无关。
 * </p>
 */
@Tag(name = "聊天历史")
@RestController
@RequestMapping("/chat/history")
public class ChatHistoryController {

    private final ChatHistoryService chatHistoryService;

    public ChatHistoryController(ChatHistoryService chatHistoryService) {
        this.chatHistoryService = chatHistoryService;
    }

    /**
     * 查询某会话最近 N 条记录。
     *
     * @param chatId 会话 ID，与 LoveApp 的 chatId 一致
     * @param limit  最多返回条数，默认 20；服务端上限见 Service
     */
    @Operation(summary = "查询某会话最近 N 条聊天记录（时间正序）")
    @GetMapping
    public BaseResponse<Map<String, Object>> list(
            @RequestParam String chatId,
            @RequestParam(defaultValue = "20") int limit) {
        List<ChatHistoryItemVO> messages = chatHistoryService.listRecent(chatId, limit);
        long total = chatHistoryService.count(chatId);

        Map<String, Object> data = new HashMap<>();
        data.put("chatId", chatId);
        data.put("total", total);       // 该会话历史总条数（不受 limit 截断）
        data.put("limit", limit);
        data.put("messages", messages); // 最近 limit 条，时间正序
        return ResultUtils.success(data);
    }

    @Operation(summary = "列出存在历史记录的会话 ID")
    @GetMapping("/conversations")
    public BaseResponse<List<String>> listConversations() {
        return ResultUtils.success(chatHistoryService.listConversationIds());
    }

    @Operation(summary = "清空某会话的全部聊天历史")
    @DeleteMapping
    public BaseResponse<Boolean> clear(@RequestParam String chatId) {
        chatHistoryService.clear(chatId);
        return ResultUtils.success(true);
    }
}
