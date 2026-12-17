package org.asura.ai.service.impl;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.Resource;
import org.asura.ai.entity.ConversationMemory;
import org.asura.ai.mapper.ConversationMemoryMapper;
import org.asura.ai.service.RAGService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * RAG（Retrieval-Augmented Generation）服务实现类
 * 基于向量检索和大语言模型实现智能问答
 */
@Service
public class RAGServiceImpl implements RAGService {

    private static final Logger logger = LoggerFactory.getLogger(RAGServiceImpl.class);

    @Resource
    private VectorStore vectorStore;

    /**
     * 没有配置模型（{@code spring.ai.model.chat=none} 或没有 key）时这里是空的，应用仍要能启动。
     * 用 {@code ObjectProvider} 而不是直接注入，是为了让"没有模型"成为一种可运行的正常状态。
     */
    @Resource
    private ObjectProvider<ChatModel> chatModelProvider;

    /** 构建一次复用：ChatClient 是线程安全的，原来每次提问都 build 一遍纯属浪费 */
    private ChatClient chatClient;

    @Resource
    private ConversationMemoryMapper conversationMemoryMapper;

    /** 最大对话历史条数 */
    private static final int MAX_HISTORY_SIZE = 10;

    /** RAG提示词模板（无上下文） */
    private static final String RAG_PROMPT_TEMPLATE = """
            请根据以下提供的知识库内容来回答用户的问题。

            知识库内容:
            {document_content}

            用户问题:
            {question}

            请仅根据提供的知识库内容进行回答。如果知识库中没有相关信息，请回答"根据知识库内容，我无法回答这个问题。"
            """;

    /** RAG提示词模板（带上下文） */
    private static final String RAG_CONTEXT_PROMPT_TEMPLATE = """
            请根据以下提供的知识库内容和对话历史来回答用户的问题。

            对话历史:
            {conversation_history}

            知识库内容:
            {document_content}

            用户问题:
            {question}

            请结合对话历史理解上下文，并仅根据提供的知识库内容进行回答。
            如果知识库中没有相关信息，请回答"根据知识库内容，我无法回答这个问题。"
            """;

    @PostConstruct
    void initChatClient() {
        ChatModel chatModel = chatModelProvider.getIfAvailable();
        if (chatModel == null) {
            logger.warn("没有可用的 ChatModel（spring.ai.model.chat=none），问答接口将只返回检索结果");
            return;
        }
        this.chatClient = ChatClient.builder(chatModel).build();
        logger.info("已装配 ChatModel: {}", chatModel.getClass().getSimpleName());
    }

    /**
     * 把检索结果和问题拼成提示词交给模型；模型不可用时降级为"只回检索片段"，
     * 这样没有 API key 也能把整条链路跑通、看到召回质量。
     */
    private String answer(String documentContent, String conversationHistory, String question) {
        if (chatClient == null) {
            return "【未配置模型】没有可用的 ChatModel，请设置 DEEPSEEK_API_KEY 后重试。\n\n"
                    + "本次检索到的知识库片段：\n" + documentContent;
        }
        String template = conversationHistory == null ? RAG_PROMPT_TEMPLATE : RAG_CONTEXT_PROMPT_TEMPLATE;
        Map<String, Object> params = new java.util.HashMap<>();
        params.put("document_content", documentContent);
        params.put("question", question);
        if (conversationHistory != null) {
            params.put("conversation_history", conversationHistory);
        }
        Prompt prompt = new PromptTemplate(template).create(params);
        String answer = chatClient.prompt(prompt).call().content();
        if (answer == null) {
            throw new IllegalStateException("模型返回了空内容");
        }
        return answer;
    }

    /**
     * 回答用户问题（无上下文）
     * 从向量存储中检索相关文档，构建提示词并调用大语言模型
     * @param question 用户问题
     * @return 回答内容
     */
    @Override
    public String ask(String question) {
        requireQuestion(question);
        try {
            SearchRequest searchRequest = SearchRequest.builder().query(question).topK(5).build();
            List<Document> retrievedDocs = vectorStore.similaritySearch(searchRequest);

            StringBuilder documentContent = new StringBuilder();
            for (Document doc : retrievedDocs) {
                documentContent.append(doc.getText()).append("\n\n");
            }

            String answer = answer(documentContent.toString(), null, question);
            logger.info("问答完成，问题: {}, 回答长度: {}", abbreviate(question), answer.length());
            return answer;
        } catch (Exception e) {
            logger.error("查询失败", e);
            return "查询失败: " + describe(e);
        }
    }

    /**
     * 回答用户问题（带上下文）
     * 获取对话历史，构建包含上下文的提示词，调用大语言模型并保存对话记录
     * @param question 用户问题
     * @param conversationId 对话ID
     * @return 回答内容
     */
    @Override
    @Transactional
    public String askWithContext(String question, String conversationId) {
        requireQuestion(question);
        try {
            List<ConversationMemory> history = conversationMemoryMapper.selectByConversationId(conversationId);
            // 复制一份再排序：mapper 返回值可能不可变（List.of 之类），
            // 直接 sort 会抛 UnsupportedOperationException，被外层 catch 吞成"查询失败: null"，
            // 表现为"一旦有历史记录就答不出来"。null 也一并兜住。
            history = history == null ? new ArrayList<>() : new ArrayList<>(history);
            history.sort(Comparator.comparing(ConversationMemory::getCreatedAt));

            StringBuilder conversationHistory = new StringBuilder();
            int startIndex = Math.max(0, history.size() - MAX_HISTORY_SIZE);
            for (int i = startIndex; i < history.size(); i++) {
                ConversationMemory memory = history.get(i);
                conversationHistory.append(memory.getRole()).append(": ").append(memory.getContent()).append("\n");
            }

            SearchRequest searchRequest = SearchRequest.builder().query(question).topK(5).build();
            List<Document> retrievedDocs = vectorStore.similaritySearch(searchRequest);

            StringBuilder documentContent = new StringBuilder();
            for (Document doc : retrievedDocs) {
                documentContent.append(doc.getText()).append("\n\n");
            }

            String answer = answer(documentContent.toString(), conversationHistory.toString(), question);

            saveConversationMemory(conversationId, "user", question);
            saveConversationMemory(conversationId, "assistant", answer);

            logger.info("上下文问答完成，会话ID: {}, 问题: {}", conversationId, abbreviate(question));
            return answer;
        } catch (Exception e) {
            logger.error("上下文查询失败", e);
            return "查询失败: " + describe(e);
        }
    }

    /**
     * 空问题直接 400。
     *
     * <p>否则它会一路走到 {@code SearchRequest.builder().query(null)} 或者提示词模板里，
     * 被最外层的 {@code catch (Exception)} 吞成 200 + "查询失败: ..."，调用方以为是自己问得不好。
     */
    private static void requireQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new IllegalArgumentException("问题不能为空");
        }
    }

    /** 日志里只留问题前 30 个字：整段问题进日志既占地方，也可能是用户隐私 */
    private static String abbreviate(String question) {
        return question.length() > 30 ? question.substring(0, 30) + "..." : question;
    }

    /**
     * 异常自带消息为空时退回异常类型名。
     *
     * <p>这句文本会直接返回给调用方，原来是 {@code "查询失败: " + e.getMessage()}：
     * {@code NullPointerException} 之类没有 message 的异常就会变成"查询失败: null"，
     * 用户拿着这句话没法反馈、也没法自查。
     */
    private static String describe(Throwable e) {
        String message = e.getMessage();
        return message == null || message.isBlank()
                ? e.getClass().getSimpleName()
                : message;
    }

    /**
     * 保存对话记忆
     * @param conversationId 对话ID
     * @param role 角色（user/assistant）
     * @param content 内容
     */
    private void saveConversationMemory(String conversationId, String role, String content) {
        ConversationMemory memory = new ConversationMemory();
        memory.setConversationId(conversationId);
        memory.setRole(role);
        memory.setContent(content);
        memory.setCreatedAt(LocalDateTime.now());
        conversationMemoryMapper.insert(memory);
    }

    /**
     * 清除对话历史
     * 删除指定对话ID的所有历史记录
     * @param conversationId 对话ID
     */
    @Override
    @Transactional
    public void clearConversation(String conversationId) {
        conversationMemoryMapper.deleteByConversationId(conversationId);
        logger.info("清除对话历史，会话ID: {}", conversationId);
    }
}