package org.asura.mybatisplus.druid.dynamic.datasource;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;

/**
 * 启动入口：真起上下文要连三个 MySQL 库，那是 IT 的事；这里静态 mock 覆盖胶水行。
 */
class AsuraDruidDynamicDatasourceApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> springApplication = Mockito.mockStatic(SpringApplication.class)) {
            springApplication.when(() -> SpringApplication.run(
                            AsuraDruidDynamicDatasourceApplication.class, "--server.port=0"))
                    .thenReturn(null);

            AsuraDruidDynamicDatasourceApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(
                    AsuraDruidDynamicDatasourceApplication.class, "--server.port=0"));
        }
    }
}
