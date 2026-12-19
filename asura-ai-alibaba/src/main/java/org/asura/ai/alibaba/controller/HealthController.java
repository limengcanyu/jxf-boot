package org.asura.ai.alibaba.controller;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.response.HealthResponse;
import org.asura.ai.alibaba.service.MemoryService;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 健康检查。
 *
 * <p>比原来多两个信息：DashScope Key 配了没有、存储走的 Redis 还是内存。
 * 原来只有一句固定的 {@code version: 1.0.0-SNAPSHOT}，无法回答"为什么对话接口 503"。
 */
@Slf4j
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final AiProperties properties;
    private final MemoryService memoryService;
    private final VectorStoreService vectorStoreService;
    private final String dashscopeApiKey;

    public HealthController(AiProperties properties,
                            MemoryService memoryService,
                            VectorStoreService vectorStoreService,
                            @Value("${spring.ai.dashscope.api-key:}") String dashscopeApiKey) {
        this.properties = properties;
        this.memoryService = memoryService;
        this.vectorStoreService = vectorStoreService;
        this.dashscopeApiKey = dashscopeApiKey;
    }

    @GetMapping
    public HealthResponse health() {
        String dashscope = (dashscopeApiKey == null || dashscopeApiKey.isBlank()) ? "MISSING" : "CONFIGURED";
        return new HealthResponse(
                "UP",
                "asura-ai-alibaba",
                properties.version(),
                dashscope,
                memoryService.storageType(),
                vectorStoreService.storageType());
    }
}
