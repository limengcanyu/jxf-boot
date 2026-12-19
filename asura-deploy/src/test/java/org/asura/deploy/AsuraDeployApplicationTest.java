package org.asura.deploy;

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
 * 启动类。jib / jkube / spring-boot 三个插件都指向它，拼错一个字母的后果是镜像里没有 mainClass。
 */
class AsuraDeployApplicationTest {

    @Test
    @DisplayName("是 Spring Boot 应用入口")
    void isSpringBootApplication() {
        assertThat(AsuraDeployApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }

    @Test
    @DisplayName("main 把 args 原样交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--spring.profiles.active=prd"};

        try (MockedStatic<SpringApplication> spring = mockStatic(SpringApplication.class)) {
            AsuraDeployApplication.main(args);

            spring.verify(() -> SpringApplication.run(eq(AsuraDeployApplication.class), same(args)));
        }
    }

    @Test
    @DisplayName("启动类能直接实例化")
    void canBeInstantiated() {
        assertThat(new AsuraDeployApplication()).isNotNull();
    }

}