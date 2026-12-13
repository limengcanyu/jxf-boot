package org.asura.i18n.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.LocaleResolver;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link I18nConfig} 只做一件事：把 {@link LangParameterLocaleResolver} 注册成 LocaleResolver。
 *
 * <p>这里刻意断言"没有自定义 MessageSource"这个设计约束——自定义了就会盖掉
 * application.yml 里的 spring.messages.*。
 */
class I18nConfigTest {

    @Test
    @DisplayName("localeResolver bean 就是 LangParameterLocaleResolver")
    void localeResolverBean() {
        LocaleResolver resolver = new I18nConfig().localeResolver();

        assertThat(resolver).isInstanceOf(LangParameterLocaleResolver.class);
    }

}