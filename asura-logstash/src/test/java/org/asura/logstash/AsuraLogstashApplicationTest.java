package org.asura.logstash;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 启动类只有一行，但"能起来"这件事本身是日志模块的前提：
 * 配错 appender 时应用照常启动、日志一条不通，所以启动路径必须有人跑过。
 */
class AsuraLogstashApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，且能直接实例化")
    void declaresAnnotation() {
        assertThat(AsuraLogstashApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(new AsuraLogstashApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraLogstashApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraLogstashApplication.class), same(args)));
        }
    }
}