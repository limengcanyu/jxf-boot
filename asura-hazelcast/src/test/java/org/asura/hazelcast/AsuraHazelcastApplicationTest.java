package org.asura.hazelcast;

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
 * 主启动类。
 *
 * <p>模块里故意有三个 {@code @SpringBootApplication}（主类 + 两个节点），主类不能顺手加 profile，
 * 否则单机示例会莫名其妙去找 cluster 配置。</p>
 */
class AsuraHazelcastApplicationTest {

    @Test
    @DisplayName("带 @SpringBootApplication")
    void declaresBootApplication() {
        assertThat(AsuraHazelcastApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("默认构造器可见且无副作用")
    void constructorHasNoSideEffects() {
        assertThat(new AsuraHazelcastApplication()).isNotNull();
    }

    @Test
    @DisplayName("main 委托给 SpringApplication.run，主类与 args 原样传下去")
    void delegatesMainToSpringApplication() {
        String[] args = {"--server.port=0"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraHazelcastApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraHazelcastApplication.class), same(args)));
        }
    }
}