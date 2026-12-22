package org.asura.guava;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 字符串响应不能声称自己是 XML。
 *
 * <p>默认的 {@link StringHttpMessageConverter} 支持十几种媒体类型（含 {@code application/xml}），
 * 而它写出的只是纯文本。实测 {@code Accept: application/xml} 打 {@code /limit/manual} 会得到
 * {@code 200} + {@code Content-Type: application/xml} + {@code 请求成功}。
 */
class PlainTextContentNegotiationConfigTest {

    private final PlainTextContentNegotiationConfig config = new PlainTextContentNegotiationConfig();

    @Test
    @DisplayName("字符串转换器只保留 text/plain，不再声称能产出 xml/json")
    void narrowsStringConverterMediaTypes() {
        List<HttpMessageConverter<?>> converters = new ArrayList<>();
        StringHttpMessageConverter stringConverter = new StringHttpMessageConverter();
        stringConverter.setSupportedMediaTypes(List.of(MediaType.TEXT_PLAIN, MediaType.APPLICATION_XML));
        converters.add(stringConverter);
        JacksonJsonHttpMessageConverter json = new JacksonJsonHttpMessageConverter();
        converters.add(json);

        config.extendMessageConverters(converters);

        // 不能顺手加 MediaType.ALL：isCompatibleWith 双向，*/* 会让 xml 也"兼容"，等于没改
        assertThat(stringConverter.getSupportedMediaTypes()).containsExactly(MediaType.TEXT_PLAIN);
        assertThat(json.getSupportedMediaTypes()).contains(MediaType.APPLICATION_JSON);
    }

    @Test
    @DisplayName("没有字符串转换器时不动其它转换器，也不能抛异常")
    void toleratesConvertersWithoutStringConverter() {
        List<HttpMessageConverter<?>> converters = new ArrayList<>();
        JacksonJsonHttpMessageConverter json = new JacksonJsonHttpMessageConverter();
        converters.add(json);

        config.extendMessageConverters(converters);

        assertThat(converters).containsExactly(json);
    }
}