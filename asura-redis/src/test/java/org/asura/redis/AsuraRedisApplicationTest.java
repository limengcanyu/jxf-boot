package org.asura.redis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AsuraRedisApplicationTest {

    @Test
    @DisplayName("main 只把参数交给 SpringApplication")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraRedisApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
        assertThat(new AsuraRedisApplication()).isNotNull();
    }

    @Test
    @DisplayName("/hello 写一个 3 秒过期的 key 再读回来，返回 hello")
    void helloWritesAndReadsKey() {
        StringRedisTemplate template = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> ops = mock(ValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        when(ops.get("key")).thenReturn("2026-01-01 00:00:00");

        AsuraRedisApplication app = new AsuraRedisApplication();
        ReflectionTestUtils.setField(app, "stringRedisTemplate", template);

        assertThat(app.hello()).isEqualTo("hello");
        verify(ops).set(eq("key"), any(String.class), eq(3L), any(java.util.concurrent.TimeUnit.class));
        verify(ops).get("key");
    }
}
