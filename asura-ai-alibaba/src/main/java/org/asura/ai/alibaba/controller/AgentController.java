package org.asura.ai.alibaba.controller;

import java.util.UUID;

import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.dto.request.ChatRequest;
import org.asura.ai.alibaba.dto.response.AgentInfoResponse;
import org.asura.ai.alibaba.dto.response.ChatResponse;
import org.asura.ai.alibaba.service.AgentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能代理接口。
 *
 * <p>新增 {@code @Valid}：{@code ChatRequest.message} 一直标着 {@code @NotBlank}，
 * 但这个 controller 从来没加过 {@code @Valid}，空消息会一路走到模型调用才报错
 * （实测返回 500 + {@code "text cannot be null or empty"}）。
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/agent")
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    /**
     * 纯对话。
     *
     * @param request 请求
     * @return 响应
     */
    @PostMapping("/chat")
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        String conversationId = conversationIdOf(request);
        String content = agentService.chat(request.message(), conversationId);
        return new ChatResponse(content, request.model(), null, conversationId);
    }

    /**
     * 带工具路由的对话。
     *
     * @param request 请求
     * @return 响应
     */
    @PostMapping("/chat/tools")
    public ChatResponse chatWithTools(@Valid @RequestBody ChatRequest request) {
        String conversationId = conversationIdOf(request);
        String content = agentService.chatWithTools(request.message(), conversationId);
        return new ChatResponse(content, request.model(), null, conversationId);
    }

    /**
     * GET 形式，便于浏览器直接试。
     *
     * @param conversationId 会话 ID
     * @param message        用户消息
     * @return 响应
     */
    @GetMapping("/chat/{conversationId}")
    public ChatResponse chatGet(@PathVariable String conversationId, @RequestParam String message) {
        String content = agentService.chat(message, conversationId);
        return new ChatResponse(content, ChatRequest.DEFAULT_MODEL, null, conversationId);
    }

    /**
     * 没带会话 ID 时由服务端生成并回填。
     *
     * <p>不能把 null 原样透过去：模型调用会把历史记在空会话上，客户端拿回的
     * {@code conversationId} 也是 null，续聊无从下手——这正是 {@code /api/ai/chat} 修过的坑，
     * 代理这两个入口原来还留着。
     */
    private static String conversationIdOf(ChatRequest request) {
        String conversationId = request.conversationId();
        return (conversationId == null || conversationId.isBlank())
                ? UUID.randomUUID().toString()
                : conversationId;
    }

    /**
     * 能力与工具自述，含 mock 标记。
     *
     * @return 清单
     */
    @GetMapping("/info")
    public AgentInfoResponse info() {
        return agentService.getAgentInfo();
    }
}
