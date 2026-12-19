package org.asura.i18n.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;

/**
 * 国际化配置。
 *
 * <p>这里<strong>故意不定义 {@code MessageSource}</strong>。
 * 原来有一个手写的 {@code ReloadableResourceBundleMessageSource}，写死了
 * {@code classpath:i18n/messages} 和 {@code cacheSeconds(3600)}，
 * 于是 {@code application.yml} 里那一整段 {@code spring.messages.*} 全部失效：
 * 实测 {@code --spring.messages.basename=file:/tmp/i18n/messages} 传进去毫无反应，
 * dev profile 的 {@code cache-duration: 0s}（改资源文件即时生效）也从来没起过作用。
 *
 * <p>删掉它之后交给 Spring Boot 的 {@code MessageSourceAutoConfiguration}，
 * basename、encoding、cache-duration、fallback-to-system-locale 全部按配置走。
 *
 * <p>响应编码不在这里管：{@code server.servlet.encoding.force=true} 已经统一了
 * 请求与响应的 UTF-8，再加一个 {@code StringHttpMessageConverter} 和
 * "所有响应 setContentType(application/json)" 的拦截器只是重复，还会把错误页也变成 JSON。
 */
@Configuration
public class I18nConfig {

    @Bean
    public LocaleResolver localeResolver() {
        return new LangParameterLocaleResolver();
    }

}