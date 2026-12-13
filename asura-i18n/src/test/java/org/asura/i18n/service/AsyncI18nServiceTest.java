package org.asura.i18n.service;

import org.asura.i18n.support.I18nTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link AsyncI18nService}：Locale 是显式参数，不依赖线程继承。
 *
 * <p>这里没有 @Async 代理，方法体是同步执行的——正好单独验证
 * "传进来的 Locale 一定生效、执行完把线程 Locale 还原"。
 */
class AsyncI18nServiceTest {

    private final AsyncI18nService service = new AsyncI18nService();

    @BeforeEach
    void setUp() {
        I18nTestSupport.install();
        LocaleContextHolder.setLocale(Locale.ENGLISH);
    }

    @AfterEach
    void tearDown() {
        LocaleContextHolder.resetLocaleContext();
        I18nTestSupport.reset();
    }

    @Test
    @DisplayName("传入 zh_CN 就返回中文，且不依赖调用线程的 Locale")
    void usesPassedLocale() {
        CompletableFuture<String> future = service.describeAsync(Locale.of("zh", "CN"));

        assertThat(future).isCompleted();
        assertThat(future.join()).isEqualTo("成功");
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("传入 en 返回英文")
    void englishLocale() {
        assertThat(service.describeAsync(Locale.ENGLISH).join()).isEqualTo("Success");
    }

}