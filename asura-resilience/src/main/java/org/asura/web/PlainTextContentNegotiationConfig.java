package org.asura.web;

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
 * {@code application/json}、{@code application/xml} 全都算作它"能产出"——因为它只负责写字符串，
 * 不管这段字符串是不是合法 JSON/XML。于是 {@code Accept: application/xml} 打到返回 String 的接口，
 * 客户端拿到的是 {@code Content-Type: application/xml} + 一段纯文本 {@code limiter1 result}：
 * 声明与内容不符，任何按 XML 解析的客户端都会炸，而这恰恰是最难排查的一类"看起来 200 成功"。
 *
 * <p>把支持的类型收窄成 {@code text/plain} 后，这类请求会在服务端被明确拒成 406（带
 * {@code producible} 列表的信封），而不是发一个撒谎的 200。
 */
@Configuration
public class PlainTextContentNegotiationConfig implements WebMvcConfigurer {

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        converters.stream()
                .filter(StringHttpMessageConverter.class::isInstance)
                .map(StringHttpMessageConverter.class::cast)
                // 注意不能加 MediaType.ALL 兜底：isCompatibleWith 是双向的，*/* 会让 application/xml
                // 也"兼容"，等于什么都没收窄（第一版就是这么写的，实测 Accept: xml 依旧 200 +
                // Content-Type: application/xml）。不带 Accept 头的请求由内容协商给成 */*，
                // 仍然会选到 text/plain，普通调用不受影响。
                .forEach(converter -> converter.setSupportedMediaTypes(List.of(MediaType.TEXT_PLAIN)));
    }
}