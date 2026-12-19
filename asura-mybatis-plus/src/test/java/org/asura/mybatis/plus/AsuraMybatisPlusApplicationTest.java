package org.asura.mybatis.plus;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;


/**
 * 启动入口。
 * <p>
 * 只验证 {@code main} 确实把启动类交给了 SpringApplication：真起上下文需要数据库，
 * 那属于 IT 的事；这里用静态 mock 把 {@code SpringApplication.run} 拦下来，
 * 纯单测就能覆盖这行胶水代码。
 */
class AsuraMybatisPlusApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> springApplication = Mockito.mockStatic(SpringApplication.class)) {
            springApplication.when(() -> SpringApplication.run(AsuraMybatisPlusApplication.class, "--server.port=0"))
                    .thenReturn(null);

            AsuraMybatisPlusApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(AsuraMybatisPlusApplication.class, "--server.port=0"));
        }
    }
}