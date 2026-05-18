package com.ai.ailoveassistant.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class LoveApp12RoundTest {

    @Autowired
    private LoveApp loveApp;

    private static final String CHAT_ID = "test-12-rounds";

    private static final String[] USER_MESSAGES = {
            "你好",
            "我想咨询一下感情问题",
            "我是单身，25岁",
            "最近喜欢上了一个同事",
            "但我们平时几乎没说过话",
            "我应该怎么迈出第一步？",
            "我有点害怕被拒绝",
            "如果约她吃饭，什么时间比较合适？",
            "她工作很忙，经常加班",
            "我是不是应该先和她做朋友？",
            "她好像和一个男同事关系不错",
            "好的，谢谢你的建议"
    };

    @Test
    void twelveRoundChat() {
        for (int i = 0; i < USER_MESSAGES.length; i++) {
            String user = USER_MESSAGES[i];
            String ai = loveApp.doChat(CHAT_ID, user);
            System.out.println("ROUND|" + (i + 1) + "|USER|" + user);
            System.out.println("ROUND|" + (i + 1) + "|AI|" + ai);
        }
    }

    @Test
    void testDoChat() {
        String reply = loveApp.doChat("idea-test-001", "你好，我想咨询感情问题");
        System.out.println(reply);
    }

    @Test
    void testDoChatWithReport() {
        LoveApp.LoveReport report = loveApp.doChatWithReport(
                "我和对象最近总吵架，怎么办？",
                "idea-test-001"
        );
        System.out.println(report.title());
        System.out.println(report.suggestions());
    }
}
