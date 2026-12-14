package org.asura.ddd.structure;

import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.assertj.core.api.Assertions.assertThat;

/** 启动类：确认 main 把参数原样交给 SpringApplication，且类上带自动装配注解。 */
class AsuraDddStructureApplicationTest {

    @Test
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};
        try (MockedStatic<SpringApplication> application = Mockito.mockStatic(SpringApplication.class)) {
            application.when(() -> SpringApplication.run(AsuraDddStructureApplication.class, args))
                    .thenReturn(null);

            AsuraDddStructureApplication.main(args);

            application.verify(() -> SpringApplication.run(AsuraDddStructureApplication.class, args));
        }
    }

    @Test
    void applicationCanBeInstantiated() {
        assertThat(new AsuraDddStructureApplication()).isNotNull();
    }

    @Test
    void applicationIsAnnotatedForComponentScan() {
        assertThat(AsuraDddStructureApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }
}