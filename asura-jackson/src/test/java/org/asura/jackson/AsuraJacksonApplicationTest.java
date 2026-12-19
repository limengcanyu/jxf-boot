package org.asura.jackson;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类。注解、入口委托各一条——它们出错时编译通过、只有起服务才知道。
 */
class AsuraJacksonApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraJacksonApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("main 把参数原样交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraJacksonApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraJacksonApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("启动类能直接实例化")
    void canBeInstantiated() {
        assertThat(new AsuraJacksonApplication()).isNotNull();
    }

}