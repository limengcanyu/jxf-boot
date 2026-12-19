package org.asura.fastexcel;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

/**
 * 启动类的 {@code main} 用 mock 掉 {@code SpringApplication.run} 的方式覆盖，不起端口。
 */
@DisplayName("AsuraFastexcelApplication：启动入口")
class AsuraFastexcelApplicationTest {

    @Test
    @DisplayName("main 把本模块启动类交给 SpringApplication.run")
    void mainDelegates() {
        try (MockedStatic<SpringApplication> springApplication = mockStatic(SpringApplication.class)) {
            assertThat(new AsuraFastexcelApplication()).isNotNull();
            AsuraFastexcelApplication.main(new String[]{"--server.port=0"});

            springApplication.verify(() -> SpringApplication.run(
                    eq(AsuraFastexcelApplication.class), any(String[].class)));
        }
    }

}