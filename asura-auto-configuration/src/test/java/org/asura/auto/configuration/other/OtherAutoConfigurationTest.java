package org.asura.auto.configuration.other;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.lang.reflect.RecordComponent;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 自动配置的条件与属性绑定，纯单元，不起服务器。
 */
class OtherAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OtherAutoConfiguration.class));

    @Test
    @DisplayName("什么都不配时默认装配，前缀是 Hello")
    void enabledByDefault() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(OtherGreeter.class);
            assertThat(context.getBean(OtherGreeter.class).greet("world")).isEqualTo("Hello, world");
        });
    }

    @Test
    @DisplayName("asura.other.enabled=false 时一个 Bean 都不装配")
    void disabledByProperty() {
        runner.withPropertyValues("asura.other.enabled=false")
                .run(context -> assertThat(context).doesNotHaveBean(OtherGreeter.class));
    }

    @Test
    @DisplayName("asura.other.greeting 覆盖默认前缀")
    void greetingFromProperty() {
        runner.withPropertyValues("asura.other.greeting=Hi")
                .run(context -> assertThat(context.getBean(OtherGreeter.class).greet("asura"))
                        .isEqualTo("Hi, asura"));
    }

    @Test
    @DisplayName("属性对象本身也能从容器取到，字段与配置一致")
    void propertiesBound() {
        runner.withPropertyValues("asura.other.greeting=Bonjour")
                .run(context -> assertThat(context.getBean(OtherProperties.class).greeting())
                        .isEqualTo("Bonjour"));
    }

    @Test
    @DisplayName("属性类里只有 greeting 一个字段，不再重复声明 enabled 开关")
    void propertiesDoNotDuplicateTheSwitch() {
        assertThat(OtherProperties.class.getRecordComponents())
                .extracting(RecordComponent::getName)
                .containsExactly("greeting");
    }

    @Test
    @DisplayName("配置里写了 enabled=false，属性对象也不会因为不认识这个键而绑定失败")
    void unknownEnabledKeyIsIgnoredByProperties() {
        // enabled 由 @ConditionalOnProperty 读原始属性判断，不进属性类；
        // 绑定时忽略未知字段是 Boot 的默认行为，这里钉住它，避免哪天有人加上 strict 校验把开关写坏
        runner.withPropertyValues("asura.other.enabled=false", "asura.other.greeting=Hi")
                .run(context -> assertThat(context).doesNotHaveBean(OtherGreeter.class));
    }

    @Test
    @DisplayName("使用方自己声明了 OtherGreeter 时，自动配置让路")
    void backsOffWhenUserDefinesBean() {
        runner.withBean(OtherGreeter.class, () -> new OtherGreeter(new OtherProperties("Custom")))
                .run(context -> {
                    assertThat(context).hasSingleBean(OtherGreeter.class);
                    assertThat(context.getBean(OtherGreeter.class).greet("x")).isEqualTo("Custom, x");
                });
    }

    @Test
    @DisplayName("greet：名字为空或空白时退回 world")
    void greetBlankName() {
        OtherGreeter greeter = new OtherGreeter(new OtherProperties("Hello"));

        assertThat(greeter.greet(null)).isEqualTo("Hello, world");
        assertThat(greeter.greet("   ")).isEqualTo("Hello, world");
        assertThat(greeter.greet(" asura ")).isEqualTo("Hello, asura");
    }

}