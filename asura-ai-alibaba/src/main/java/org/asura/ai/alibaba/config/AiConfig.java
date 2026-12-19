package org.asura.ai.alibaba.config;

import org.asura.ai.alibaba.service.ResilientStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 模块装配。
 *
 * <p>这里<b>故意不</b>声明 {@code ChatClient} / {@code ChatModel} 的 {@code @Bean}：
 * 原来的 {@code AgentConfig} 注入 {@code ChatModel} 来构造 {@code ChatClient}，
 * 一旦没有 {@code AI_DASHSCOPE_API_KEY}，DashScope 的自动配置不注册模型，
 * 整个应用直接起不来（连 {@code /api/health} 都访问不到）。
 * 现在由 {@code ChatServiceImpl} 在真正调用时通过 {@code ObjectProvider} 取用，
 * 缺失就返回 503，不影响其它接口。
 */
@Configuration
@EnableConfigurationProperties(AiProperties.class)
public class AiConfig {

    /**
     * 对话记忆与向量文档共用的存储。Redis 可用就用，不可用自动降级到内存。
     *
     * @param redisTemplateProvider Redis 模板，可能不存在（未引入或禁用时）
     * @return 存储实例
     */
    @Bean
    public ResilientStore resilientStore(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        return new ResilientStore(redisTemplateProvider.getIfAvailable());
    }
}