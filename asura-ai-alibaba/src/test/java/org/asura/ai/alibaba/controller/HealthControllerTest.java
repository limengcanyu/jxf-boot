package org.asura.ai.alibaba.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.dto.response.HealthResponse;
import org.asura.ai.alibaba.service.MemoryService;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 健康检查要能回答"为什么对话接口 503"。
 *
 * <p>只回一句固定的 {@code UP} 是没有用的：真正的排查点是"Key 配了没有"和
 * "存储走 Redis 还是内存"。这里两个 Key 分支都要断言，否则 {@code CONFIGURED} 永远没人验。</p>
 */
class HealthControllerTest {

    private final MemoryService memoryService = mock(MemoryService.class);
    private final VectorStoreService vectorStoreService = mock(VectorStoreService.class);
    private final AiProperties properties = new AiProperties("1.2.3", null, null);

    @BeforeEach
    void setUp() {
        when(memoryService.storageType()).thenReturn("MEMORY");
        when(vectorStoreService.storageType()).thenReturn("REDIS");
    }

    @Test
    @DisplayName("没有 Key 时 dashscope=MISSING，两种存储介质分别回填")
    void reportsMissingKey() {
        HealthResponse response = new HealthController(properties, memoryService, vectorStoreService, "").health();

        assertThat(response.status()).isEqualTo("UP");
        assertThat(response.service()).isEqualTo("asura-ai-alibaba");
        assertThat(response.version()).isEqualTo("1.2.3");
        assertThat(response.dashscope()).isEqualTo("MISSING");
        assertThat(response.memoryStore()).isEqualTo("MEMORY");
        assertThat(response.vectorStore()).isEqualTo("REDIS");
    }

    @Test
    @DisplayName("配了 Key 时 dashscope=CONFIGURED，null 与空串都算没配")
    void reportsConfiguredKey() {
        assertThat(new HealthController(properties, memoryService, vectorStoreService, "sk-xxx").health().dashscope())
                .isEqualTo("CONFIGURED");
        assertThat(new HealthController(properties, memoryService, vectorStoreService, null).health().dashscope())
                .isEqualTo("MISSING");
    }
}