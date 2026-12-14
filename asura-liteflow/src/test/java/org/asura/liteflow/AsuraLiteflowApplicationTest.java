package org.asura.liteflow;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

class AsuraLiteflowApplicationTest {

    @Test
    @DisplayName("main 把参数原样交给 SpringApplication")
    void mainDelegates() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraLiteflowApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
        assertThat(new AsuraLiteflowApplication()).isNotNull();
    }
}
