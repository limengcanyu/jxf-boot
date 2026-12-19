package org.asura.async;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

class AsuraAsyncApplicationTest {

    @Test
    @DisplayName("main 只把参数交给 SpringApplication")
    void mainDelegatesToSpringApplication() {
        try (var staticRun = mockStatic(SpringApplication.class)) {
            AsuraAsyncApplication.main(new String[]{"--server.port=0"});

            staticRun.verify(() -> SpringApplication.run(any(Class.class), any(String[].class)));
        }
        assertThat(new AsuraAsyncApplication()).isNotNull();
    }
}
