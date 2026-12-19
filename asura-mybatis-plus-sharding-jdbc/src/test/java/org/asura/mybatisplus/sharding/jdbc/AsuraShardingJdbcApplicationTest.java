package org.asura.mybatisplus.sharding.jdbc;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;

class AsuraShardingJdbcApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        try (MockedStatic<SpringApplication> spring = Mockito.mockStatic(SpringApplication.class)) {
            spring.when(() -> SpringApplication.run(any(Class.class), any(String[].class)))
                    .thenReturn(mock(org.springframework.context.ConfigurableApplicationContext.class));

            AsuraShardingJdbcApplication.main(new String[] {"--spring.main.web-application-type=none"});

            spring.verify(() -> SpringApplication.run(eq(AsuraShardingJdbcApplication.class), any(String[].class)));
        }
    }
}