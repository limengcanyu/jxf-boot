package org.asura.ai.alibaba.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.asura.ai.alibaba.service.ResilientStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 存储 Bean 的装配。
 *
 * <p>容器里"有这个 Bean"并不等于"这个 Bean 是对的"：{@code @Bean} 方法体被改成
 * {@code return null} 时，上下文照样能起来（注入点是 {@code ObjectProvider} 之外的
 * 普通注入会失败，但本模块的消费者都在用它的方法，只在真调用时才炸）。
 * 这里直接调工厂方法，把返回值的存储介质也断言掉。
 */
class AiConfigTest {

    @Test
    @DisplayName("没有 RedisTemplate 时仍然产出可用的内存版存储，而不是 null")
    void resilientStoreFallsBackToMemoryWithoutTemplate() {
        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        ResilientStore store = new AiConfig().resilientStore(provider);

        assertThat(store).isNotNull();
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
        store.set("k", "v");
        assertThat(store.get("k")).isEqualTo("v");
    }

    @Test
    @DisplayName("配了 RedisTemplate 但连不上时，也退到内存而不是抛异常")
    void resilientStoreFallsBackWhenRedisUnreachable() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<StringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);

        ResilientStore store = new AiConfig().resilientStore(provider);

        assertThat(store).isNotNull();
        assertThat(store.type()).isEqualTo(ResilientStore.Type.MEMORY);
    }
}