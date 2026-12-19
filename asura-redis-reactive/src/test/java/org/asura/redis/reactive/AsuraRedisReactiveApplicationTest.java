package org.asura.redis.reactive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

/**
 * 启动类的 `main` 用 mock 掉 `SpringApplication.run` 的方式覆盖：
 * 真跑会去连 localhost:6380 的 Redis，单测不该依赖外部服务。
 */
class AsuraRedisReactiveApplicationTest {

    @Test
    @DisplayName("main 把本模块启动类交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> springApplication = mockStatic(SpringApplication.class)) {
            assertThat(new AsuraRedisReactiveApplication()).isNotNull();
            AsuraRedisReactiveApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(
                    eq(AsuraRedisReactiveApplication.class), any(String[].class)));
        }
    }
}
