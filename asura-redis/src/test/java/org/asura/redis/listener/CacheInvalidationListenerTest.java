package org.asura.redis.listener;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.connection.DefaultMessage;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 失效广播的消费端。
 *
 * <p>Pub/Sub 是"至多一次"，坏消息一定会出现（乱码、旧格式、被别的应用写进同一频道）。
 * 监听器必须"看不懂就跳过"，抛异常会让容器把监听器摘掉，后续消息全部丢。
 */
class CacheInvalidationListenerTest {

    private static DefaultMessage message(String body) {
        return new DefaultMessage("chan".getBytes(StandardCharsets.UTF_8), body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("正常消息按 cacheName|key 拆分并 evict")
    void evictsBySplitMessage() {
        CacheManager cacheManager = mock(CacheManager.class);
        Cache cache = mock(Cache.class);
        when(cacheManager.getCache("order")).thenReturn(cache);

        new CacheInvalidationListener(cacheManager).onMessage(message("order|O-1"), null);

        verify(cache).evict("O-1");
    }

    @Test
    @DisplayName("没有分隔符的消息被忽略，不能因为 split 越界抛异常")
    void ignoresMessageWithoutSeparator() {
        CacheManager cacheManager = mock(CacheManager.class);

        assertThatCode(() -> new CacheInvalidationListener(cacheManager).onMessage(message("garbage"), null))
                .doesNotThrowAnyException();
        verify(cacheManager, never()).getCache("garbage");
    }

    @Test
    @DisplayName("以分隔符开头或结尾的消息（cacheName 为空 / key 为空）被忽略")
    void ignoresMessageWithEmptyParts() {
        CacheManager cacheManager = mock(CacheManager.class);
        CacheInvalidationListener listener = new CacheInvalidationListener(cacheManager);

        listener.onMessage(message("|O-1"), null);
        // cacheName 为空必须整条丢掉：don't 去查 ""（查下去也只是空转，还掩盖了格式错误）
        verify(cacheManager, never()).getCache(org.mockito.ArgumentMatchers.anyString());

        listener.onMessage(message("order|"), null);
        verify(cacheManager, never()).getCache("order");
    }

    @Test
    @DisplayName("本地没有这个 cache 时打日志跳过，不抛 NPE")
    void ignoresUnknownCache() {
        CacheManager cacheManager = mock(CacheManager.class);
        when(cacheManager.getCache("unknown")).thenReturn(null);

        assertThatCode(() -> new CacheInvalidationListener(cacheManager).onMessage(message("unknown|1"), null))
                .doesNotThrowAnyException();
    }
}
