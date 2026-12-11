package org.asura.ai.alibaba.controller;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.service.ChatService;
import org.asura.ai.alibaba.service.MemoryService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对话接口。
 *
 * <p>去掉了两处 {@code (ChatServiceImpl) chatService} 强转——那说明接口少声明了方法。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/chat")
public class ChatController {

    private final ChatService chatService;
    private final MemoryService memoryService;

    public ChatController(ChatService chatService, MemoryService memoryService) {
        this.chatService = chatService;
        this.memoryService = memoryService;
    }

    /**
     * 一次性对话，服务端新建会话，响应里带回 conversationId。
     *
     * @param request 请求
     * @return 响应
     */
    @PostMapping
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        log.debug("收到对话请求: {}", request.message());
        return chatService.chat(request);
    }

    /**
     * 带记忆的对话。
     *
     * @param conversationId 会话 ID
     * @param request        请求
     * @return 响应
     */
    @PostMapping("/memory/{conversationId}")
    public ChatResponse chatWithMemory(@PathVariable String conversationId,
                                       @Valid @RequestBody ChatRequest request) {
        log.debug("收到带记忆的对话请求: conversationId={}", conversationId);
        return chatService.chatWithMemory(request, conversationId, true);
    }

    /**
     * 带记忆的对话（GET 便于浏览器直接试）。
     *
     * @param conversationId 会话 ID
     * @param message        用户消息
     * @return 响应
     */
    @GetMapping("/memory/{conversationId}")
    public ChatResponse chatWithMemoryGet(@PathVariable String conversationId,
                                          @RequestParam String message) {
        ChatRequest request = new ChatRequest(message, null, null, null, conversationId);
        return chatService.chatWithMemory(request, conversationId, true);
    }

    /**
     * 清除会话记忆，返回是否真的删掉了记录。
     *
     * @param conversationId 会话 ID
     * @return 是否删除
     */
    @DeleteMapping("/memory/{conversationId}")
    public boolean clearMemory(@PathVariable String conversationId) {
        log.debug("清除会话记忆: conversationId={}", conversationId);
        return memoryService.delete(conversationId);
    }
}
