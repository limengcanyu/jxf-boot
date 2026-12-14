package org.asura.redis.jedis;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

class AsuraRedisJedisApplicationTest {

    @Test
    @DisplayName("main 只把参数交给 SpringApplication")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraRedisJedisApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
        assertThat(new AsuraRedisJedisApplication()).isNotNull();
    }
}
