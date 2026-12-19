package org.asura.mongodb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockStatic;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * 启动类：两个注解都不能丢。
 *
 * <p>{@code @EnableTransactionManagement} 尤其容易在重构中被删掉——删了之后
 * {@code @Transactional} 静默失效，库存转账不再回滚，而且不报任何错。</p>
 */
class AsuraMongodbApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication 与 @EnableTransactionManagement，且能直接实例化")
    void declaresAnnotations() {
        assertThat(AsuraMongodbApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
        assertThat(AsuraMongodbApplication.class.getAnnotation(EnableTransactionManagement.class)).isNotNull();
        assertThat(new AsuraMongodbApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraMongodbApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraMongodbApplication.class), same(args)));
        }
    }
}