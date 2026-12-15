package org.asura.consul.controller;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 配置读取端点的两种状态：读到值、没读到值。
 *
 * <p>这个 controller 只有一行逻辑，值得测的是它的**约定**：
 * ① 返回的字段名就是 {@code appName} / {@code env}（前端和脚本按这两个名字取值）；
 * ② 没配到值时给 null，而不是自己编一个 {@code dev}——文档里那句"默认值是未配置"
 * 靠 @Value 的冒号默认值实现，这里把"字段原样透出"这一半钉住。
 */
class ConfigControllerTest {

    @Test
    @DisplayName("读到配置时原样返回两个字段")
    void returnsConfiguredValues() {
        ConfigController controller = new ConfigController();
        ReflectionTestUtils.setField(controller, "appName", "from-consul");
        ReflectionTestUtils.setField(controller, "env", "prod");

        ConfigController.ConfigView view = controller.config();

        assertThat(view.appName()).isEqualTo("from-consul");
        assertThat(view.env()).isEqualTo("prod");
    }

    @Test
    @DisplayName("没注值时为 null，不做兜底——兜底是 @Value 默认值的事")
    void returnsNullWhenFieldsNotInjected() {
        ConfigController.ConfigView view = new ConfigController().config();

        assertThat(view.appName()).isNull();
        assertThat(view.env()).isNull();
    }

    @Test
    @DisplayName("ConfigView 是 record，序列化出来只有两个属性，不会多带字段")
    void viewHasExactlyTwoComponents() {
        assertThat(ConfigController.ConfigView.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("appName", "env");
    }

    @Test
    @DisplayName("类上有 @RefreshScope，去掉之后改 KV 必须重启才生效")
    void refreshScopeIsPresent() {
        assertThat(ConfigController.class.getAnnotation(
                        org.springframework.cloud.context.config.annotation.RefreshScope.class))
                .as("没有 @RefreshScope 时，Consul 的 KV watch 刷新不会重建这个 bean")
                .isNotNull();
    }

}