package org.asura.jackson.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import tools.jackson.databind.json.JsonMapper;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * HTTP 层（Jackson 3）格式规则的入口本身。
 *
 * <p>这个类只测一件事：{@code javaTimeFormatCustomizer()} 这个 Bean 到底有没有把 module 装进 builder。
 * 整条 HTTP 链路的行为在 {@code JacksonHttpLayerTest} / {@code JacksonWiringIT} 里验，
 * 但那些测试走的是 Spring 装配后的 mapper——把 {@code return builder -> ...} 改成 {@code return null}
 * 时，只要容器里还有别的地方补了 module，链路测试照样全绿。必须直接调这个方法。
 */
class JacksonHttpConfigTest {

    @Test
    @DisplayName("customizer 不能返回 null：返回 null 等于整套 HTTP 日期格式规则静默失效")
    void customizerIsNotNull() {
        JsonMapperBuilderCustomizer customizer = new JacksonHttpConfig().javaTimeFormatCustomizer();

        assertThat(customizer).isNotNull();
    }

    @Test
    @DisplayName("customizer 装进 builder 之后 Date 走严格解析：2 月 31 日报错，正常值能解析")
    void customizerTightensDateParsing() {
        JsonMapperBuilderCustomizer customizer = new JacksonHttpConfig().javaTimeFormatCustomizer();
        JsonMapper.Builder builder = JsonMapper.builder();
        customizer.customize(builder);
        JsonMapper mapper = builder.build();

        assertThatThrownBy(() -> mapper.readValue("\"2026-02-31 10:00:00\"", Date.class))
                .as("lenient 的 SimpleDateFormat 会把这个值滚成 3 月 3 日")
                .isInstanceOf(tools.jackson.core.JacksonException.class);

        Date parsed = mapper.readValue("\"2026-12-07 10:30:00\"", Date.class);
        assertThat(mapper.writeValueAsString(parsed)).isEqualTo("\"2026-12-07 10:30:00\"");
    }
}