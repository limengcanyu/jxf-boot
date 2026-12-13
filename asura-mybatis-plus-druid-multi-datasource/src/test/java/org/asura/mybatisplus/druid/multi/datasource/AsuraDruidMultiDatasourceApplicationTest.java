package org.asura.mybatisplus.druid.multi.datasource;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;

/**
 * 启动入口。
 *
 * <p>只验证 {@code main} 确实把启动类交给了 SpringApplication：真起上下文要连三个 MySQL，
 * 那是 {@code AsuraDruidMultiDatasourceApplicationIT} 的事；这里静态 mock 拦下 run，
 * 纯单测覆盖这行胶水代码。
 */
class AsuraDruidMultiDatasourceApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> springApplication = Mockito.mockStatic(SpringApplication.class)) {
            springApplication.when(() -> SpringApplication.run(AsuraDruidMultiDatasourceApplication.class, "--server.port=0"))
                    .thenReturn(null);

            AsuraDruidMultiDatasourceApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(AsuraDruidMultiDatasourceApplication.class, "--server.port=0"));
        }
    }
}
