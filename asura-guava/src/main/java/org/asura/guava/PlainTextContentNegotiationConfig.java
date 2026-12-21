package org.asura.guava;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

/**
 * 字符串响应只声明 text/plain。
 *
 * <p>Spring 默认的 {@link StringHttpMessageConverter} 把 {@code text/plain}、{@code text/html}、
 * {@code application/json}、{@code application/xml} 全算作它"能产出"——它只负责写字符串，
 * 不管这段字符串是不是合法 JSON/XML。于是 {@code Accept: application/xml} 打到返回 String 的接口，
 * 客户端拿到 {@code Content-Type: application/xml} + 一段纯文本 {@code 请求成功}：
 * 声明与内容不符，按 XML 解析的客户端必炸，而服务端日志一切正常。
 *
 * <p>收窄后这类请求会在服务端明确拒成 406（带 {@code producible} 列表的信封），而不是发一个撒谎的 200。
 * 注意<b>不能</b>顺手加 {@link MediaType#ALL} 兜底：{@code isCompatibleWith} 是双向的，
 * 通配 {@code ALL} 会让 {@code application/xml} 也"兼容"，等于什么都没收窄。
 */
@Configuration
public class PlainTextContentNegotiationConfig implements WebMvcConfigurer {

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.stream()
                .filter(StringHttpMessageConverter.class::isInstance)
                .map(StringHttpMessageConverter.class::cast)
                .forEach(converter -> converter.setSupportedMediaTypes(List.of(MediaType.TEXT_PLAIN)));
    }
}