package org.asura.modulith.structure;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import static org.assertj.core.api.Assertions.assertThat;

/** 启动类：main 把参数原样交给 SpringApplication，类上带自动装配注解。 */
class AsuraModulithStructureApplicationTest {

    @Test
    @DisplayName("main 委托给 SpringApplication.run，不吞参数")
    void mainDelegatesToSpringApplication() {
        String[] args = {"--server.port=0"};
        try (MockedStatic<SpringApplication> application = Mockito.mockStatic(SpringApplication.class)) {
            application.when(() -> SpringApplication.run(AsuraModulithStructureApplication.class, args))
                    .thenReturn(null);

            AsuraModulithStructureApplication.main(args);

            application.verify(() -> SpringApplication.run(AsuraModulithStructureApplication.class, args));
        }
    }

    @Test
    @DisplayName("构造器可用、注解在位（隐式构造器算在注解那一行，不 new 一次就永远差一行）")
    void isInstantiableAndAnnotated() {
        assertThat(new AsuraModulithStructureApplication()).isNotNull();
        assertThat(AsuraModulithStructureApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
    }
}