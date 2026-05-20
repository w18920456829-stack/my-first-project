package com.ai.ailoveassistant.app;

import com.ai.ailoveassistant.advisor.ChatHistoryAdvisor;
import com.ai.ailoveassistant.advisor.MyLoggerAdvisor;
import com.ai.ailoveassistant.advisor.ReReadingAdvisor;
import com.ai.ailoveassistant.rag.cloud.CloudRagProperties;
import com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor;
import com.ai.ailoveassistant.rag.hybrid.HybridRagProperties;
import com.ai.ailoveassistant.rag.hybrid.RagRetrievalLoggingAdvisor;
import com.ai.ailoveassistant.rag.local.LocalRagProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import com.alibaba.cloud.ai.advisor.DocumentRetrievalAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 恋爱助手核心应用类：封装与通义千问的对话能力。
 * <p>
 * RAG 装配逻辑见构造器：根据 local / cloud / hybrid 开关三选一（混合优先），
 * 避免多个检索 Advisor 同时改写 Prompt。
 * </p>
 */
@Component
@Slf4j
public class LoveApp {

    private final ChatClient chatClient;

    private static final String SYSTEM_PROMPT = """
            请你扮演深耕恋爱心理领域的专家。开场向用户表明身份，告知用户可倾诉恋爱难题。
            围绕单身、恋爱、已婚三种状态提问：单身状态询问社交圈拓展及追求心仪对象的困扰；
            恋爱状态询问沟通、习惯差异引发的矛盾；已婚状态询问家庭责任与亲属关系处理的问题。
            引导用户详述事情经过、对方反应及自身想法，以便给出专属解决方案。
            回答时可结合系统注入的【本地知识库】与【云知识库】参考内容，优先依据检索到的 FAQ。
            """;

    private static final String REPORT_FORMAT_PROMPT = """
            除正常回复外，你必须额外输出一份恋爱分析报告，且仅通过结构化字段表达（由框架解析为 JSON）：
            - title：报告标题，可使用「会话-{chatId}的恋爱报告」这类表述；
            - suggestions：3～5 条具体、可执行的建议，字符串列表。
            """;

    public LoveApp(ChatModel dashscopeChatModel,
                   ChatMemory chatMemory,
                   MyLoggerAdvisor myLoggerAdvisor,
                   ReReadingAdvisor reReadingAdvisor,
                   ChatHistoryAdvisor chatHistoryAdvisor,
                   RagRetrievalLoggingAdvisor ragRetrievalLoggingAdvisor,
                   LocalRagProperties localRagProperties,
                   CloudRagProperties cloudRagProperties,
                   HybridRagProperties hybridRagProperties,
                   ObjectProvider<HybridKnowledgeAdvisor> hybridKnowledgeAdvisorProvider,
                   ObjectProvider<QuestionAnswerAdvisor> localQuestionAnswerAdvisorProvider,
                   ObjectProvider<DocumentRetrievalAdvisor> cloudDocumentRetrievalAdvisorProvider) {
        boolean localEnabled = localRagProperties.isEnabled();
        boolean cloudEnabled = cloudRagProperties.isEnabled();
        // 三者同时为 true 才走混合 Advisor；否则按单库分别挂载
        boolean hybridMode = hybridRagProperties.isEnabled() && localEnabled && cloudEnabled;

        List<Advisor> advisors = new ArrayList<>(List.of(
                myLoggerAdvisor,
                reReadingAdvisor,
                ragRetrievalLoggingAdvisor,
                MessageChatMemoryAdvisor.builder(chatMemory).order(15).build(),
                chatHistoryAdvisor
        ));

        if (hybridMode) {
            hybridKnowledgeAdvisorProvider.ifAvailable(advisors::add);
            log.info("RAG 模式：混合（本地 pgvector + 百炼云知识库）");
        } else {
            if (localEnabled) {
                // 插在 History 之前，与混合模式下单 Advisor 的位置一致
                localQuestionAnswerAdvisorProvider.ifAvailable(qa ->
                        advisors.add(advisors.size() - 1, qa));
                log.info("RAG 模式：仅本地 pgvector");
            }
            if (cloudEnabled) {
                cloudDocumentRetrievalAdvisorProvider.ifAvailable(advisor ->
                        advisors.add(advisors.size() - 1, advisor));
                log.info("RAG 模式：仅百炼云知识库");
            }
        }

        if (!localEnabled && !cloudEnabled) {
            log.info("RAG 未启用（app.rag.local.enabled 与 app.rag.cloud.enabled 均为 false）");
        }

        this.chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultSystem(SYSTEM_PROMPT)
                .defaultAdvisors(advisors)
                .build();
    }

    public String doChat(String chatId, String message) {
        String content = chatClient.prompt()
                .user(message)
                .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
                .call()
                .content();
        log.info("chatId={}, response={}", chatId, content);
        return content;
    }

    public LoveReport doChatWithReport(String message, String chatId) {
        String reportSystem = SYSTEM_PROMPT + REPORT_FORMAT_PROMPT.replace("{chatId}", chatId);

        LoveReport loveReport = chatClient.prompt()
                .system(reportSystem)
                .user(message)
                .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
                .call()
                .entity(LoveReport.class);

        log.info("chatId={}, loveReport={}", chatId, loveReport);
        return loveReport;
    }

    public record LoveReport(String title, List<String> suggestions) {
    }
}
