package org.asura.redis.service;

import org.asura.redis.config.AsuraRedisProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CacheInvalidationPublisherTest {

    private StringRedisTemplate template;

    private AsuraRedisProperties properties;

    private CacheInvalidationPublisher publisher;

    @BeforeEach
    void setUp() {
        template = mock(StringRedisTemplate.class);
        properties = new AsuraRedisProperties();
        publisher = new CacheInvalidationPublisher(template, properties);
    }

    @Test
    @DisplayName("消息体是 cacheName|key，发到配置的频道")
    void publishesToConfiguredChannel() {
        publisher.publish("order", "O-1");

        verify(template).convertAndSend("asura:cache:invalidate", "order|O-1");
    }

    @Test
    @DisplayName("频道可配置——多环境共用 Redis 时靠频道隔离")
    void usesConfiguredChannel() {
        properties.setInvalidationChannel("chan-x");

        publisher.publish("order", "1");

        verify(template).convertAndSend("chan-x", "order|1");
    }

    @Test
    @DisplayName("cacheName 或 key 为空、含分隔符时直接拒绝：否则接收端会切错字段")
    void rejectsBlankOrAmbiguousParts() {
        assertThatThrownBy(() -> publisher.publish(null, "1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish("order", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> publisher.publish("or|der", "1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("|");
        assertThatThrownBy(() -> publisher.publish("order", "O|1"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
