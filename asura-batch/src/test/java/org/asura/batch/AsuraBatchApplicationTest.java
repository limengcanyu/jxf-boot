package org.asura.batch;

import org.asura.batch.config.BatchProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类与配置绑定。
 */
class AsuraBatchApplicationTest {

    @Test
    @DisplayName("main 把参数原样交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraBatchApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
    }

    @Test
    @DisplayName("配置项是 record：五个字段原样回读")
    void batchPropertiesRoundTrip() {
        BatchProperties properties = new BatchProperties("work", "classpath:in.csv", 3, 5, 10);

        assertThat(properties.workDir()).isEqualTo("work");
        assertThat(properties.inputFile()).isEqualTo("classpath:in.csv");
        assertThat(properties.chunkSize()).isEqualTo(3);
        assertThat(properties.skipLimit()).isEqualTo(5);
        assertThat(properties.generateCount()).isEqualTo(10);
    }
}
