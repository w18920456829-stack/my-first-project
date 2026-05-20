/**
 * <b>混合 RAG 包</b>：当「本地 + 云」同时开启时，用<b>一个</b> Advisor 完成双库检索并合并结果。
 * <p>
 * <b>为什么需要这个包？</b>
 * 若同时挂载 Spring 自带的 {@code QuestionAnswerAdvisor}（本地）和
 * {@code DocumentRetrievalAdvisor}（云），一次对话会：
 * <ul>
 *   <li>改两次 Prompt，容易互相覆盖；</li>
 *   <li>无法把结果分成【本地】【云】两块给模型看。</li>
 * </ul>
 * 因此用 {@link com.ai.ailoveassistant.rag.hybrid.HybridKnowledgeAdvisor} 统一处理。
 * <p>
 * <b>一次 doChat 里 Advisor 的执行顺序（order 越小越先执行 before）</b>
 * <pre>
 *   0  MyLoggerAdvisor
 *  10  ReReadingAdvisor          ← 改写用户问题，并把「原文」放进 context
 *  15  MessageChatMemoryAdvisor
 *  49  HybridKnowledgeAdvisor    ← 【本包核心】双库检索 + 拼进 UserMessage
 *  55  RagRetrievalLoggingAdvisor ← 读 context 打日志，不改请求
 * 100  ChatHistoryAdvisor        ← 包一层 call，落库
 *       → 通义千问
 * </pre>
 * <p>
 * <b>HybridKnowledgeAdvisor.before 做了什么（白话）</b>
 * <ol>
 *   <li>从 context 取出用户<b>原问题</b>（不是 Re2 改写后的长句）</li>
 *   <li>用原问题查 pgvector → localDocs</li>
 *   <li>用原问题调百炼 API → cloudDocs</li>
 *   <li>把两段资料 + 原问题拼成一条新的 UserMessage，替换掉原来的「短问题」</li>
 *   <li>模型接下来看到的用户输入 = 资料很全的一条消息</li>
 * </ol>
 */
package com.ai.ailoveassistant.rag.hybrid;
