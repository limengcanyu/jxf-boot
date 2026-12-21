package org.asura.rocketmq;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类：main 只做一件事——把本类和参数交给 SpringApplication。
 * 真启动由 IT 覆盖，这里只钉住入口没被写歪。
 */
class AsuraRocketmqApplicationTest {

    @Test
    @DisplayName("main 委托给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> mocked = mockStatic(SpringApplication.class)) {
            // 构造一次：让类的实例初始化也走到，jacoco 把类声明行算在构造器上
            new AsuraRocketmqApplication();
            AsuraRocketmqApplication.main(new String[]{"--server.port=0"});

            mocked.verify(() -> SpringApplication.run(eq(AsuraRocketmqApplication.class), any(String[].class)));
        }
    }
}
