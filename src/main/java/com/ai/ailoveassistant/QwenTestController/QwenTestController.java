package com.ai.ailoveassistant.QwenTestController;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class QwenTestController {

    private final ChatClient chatClient;

    @Value("${spring.ai.dashscope.chat.options.model:qwen-plus}")
    private String model;

    public QwenTestController(ChatClient.Builder builder) {
        this.chatClient = builder.build();
    }

    @GetMapping("/ai/test")
    public String test(@RequestParam(defaultValue = "请只回复：连接成功") String message) {
        String response = chatClient.prompt()
                .system("你是一个用于测试阿里云百炼连接是否成功的助手，回答必须简短。")
                .user(message)
                .call()
                .content();

        return "model = " + model + "\nresponse = " + response;
    }
}