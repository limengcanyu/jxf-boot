package org.asura.elasticsearch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类：main 只负责把参数交给 SpringApplication。
 */
class AsuraElasticsearchApplicationTest {

    @Test
    @DisplayName("main 委托给 SpringApplication.run，自身不留逻辑")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraElasticsearchApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
        assertThat(new AsuraElasticsearchApplication()).isNotNull();
    }
}
