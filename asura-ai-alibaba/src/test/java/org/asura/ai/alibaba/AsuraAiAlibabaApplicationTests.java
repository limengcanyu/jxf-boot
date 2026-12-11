package org.asura.ai.alibaba;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 上下文加载。没有 API Key、也没有 Redis 时必须能起来——
 * 原来的 {@code AgentConfig} 强制注入 {@code ChatModel}，缺 Key 直接启动失败。
 */
@ActiveProfiles("local")
@SpringBootTest(properties = {
        "spring.data.redis.port=1",
        "spring.ai.dashscope.api-key="
})
class AsuraAiAlibabaApplicationTests {

    @Test
    void contextLoads() {
    }
}
