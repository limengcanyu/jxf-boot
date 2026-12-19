package org.asura.jackson;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import org.asura.jackson.dto.Person;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证 Spring 容器里注入的确实是我们配置过的 ObjectMapper，而不是 Boot 的默认实例。
 */
@SpringBootTest
class JacksonWiringIT {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("容器中的 ObjectMapper 已应用自定义配置")
    void objectMapperBeanIsCustomized() {
        assertThat(objectMapper.isEnabled(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)).isFalse();
        assertThat(objectMapper.getSerializationConfig().getTimeZone().getID()).isEqualTo("Asia/Shanghai");
    }

    @Test
    @DisplayName("容器里的 ObjectMapper 也是严格口径：2 月的 31 日直接拒绝")
    void objectMapperBeanIsStrict() {
        assertThatThrownBy(() -> objectMapper.readValue("{\"localDate\":\"2026-02-31\"}", Person.class))
                .isInstanceOf(InvalidFormatException.class)
                .hasMessageContaining("Invalid date 'FEBRUARY 31'");
    }
}
