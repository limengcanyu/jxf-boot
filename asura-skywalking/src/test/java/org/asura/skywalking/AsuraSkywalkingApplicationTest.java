package org.asura.skywalking;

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
 * 启动类。
 *
 * <p>这个类原来是"启动类 + 控制器"混在一起，接口路径被拼成 {@code //hello}；现在只留启动职责。
 * 断言 {@code main} 传下去的主类，是因为复制一份示例时忘改参数不会编译失败，
 * 只会让 Spring 去扫一个空包、然后"正常启动"但一个接口都没有。
 */
class AsuraSkywalkingApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication，且没有把控制器注解留在启动类上")
    void isPureSpringBootApplication() {
        assertThat(AsuraSkywalkingApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraSkywalkingApplication.class.getAnnotation(
                org.springframework.web.bind.annotation.RestController.class)).isNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraSkywalkingApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraSkywalkingApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraSkywalkingApplication.class), same(args)));
        }
    }
}