package org.asura.multi.datasource.transaction;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类的 {@code main} 用一个 mock 掉 {@code SpringApplication.run} 的用例覆盖：
 * 真跑会去连本机的 MySQL 与 MongoDB，单测不该有这种依赖。
 */
class AsuraMultiDatasourceTransactionApplicationTest {

    @Test
    @DisplayName("main 把本模块的启动类交给 SpringApplication.run")
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> springApplication = mockStatic(SpringApplication.class)) {
            assertThat(new AsuraMultiDatasourceTransactionApplication()).isNotNull();
            AsuraMultiDatasourceTransactionApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(
                    eq(AsuraMultiDatasourceTransactionApplication.class), any(String[].class)));
        }
    }
}