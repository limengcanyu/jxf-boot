package org.asura.i18n;

import org.asura.i18n.config.LangParameterLocaleResolver;
import org.asura.i18n.controller.EnumI18nController;
import org.asura.i18n.startup.EnumCodeValidator;
import org.asura.i18n.utils.I18nEnumUtils;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.web.servlet.LocaleResolver;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文能起来，且关键装配都在：LocaleResolver、I18nEnumUtils、启动校验器。
 *
 * <p>用 dev profile 与 IT 保持一致（messages cache-duration=0s），
 * 这样改资源文件不会被 1 小时的缓存挡住。
 */
@SpringBootTest(properties = "spring.profiles.active=dev")
class AsuraI18nApplicationTest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("上下文加载成功，LocaleResolver 是自己的实现")
    void contextLoads() {
        assertThat(context.getBean(LocaleResolver.class)).isInstanceOf(LangParameterLocaleResolver.class);
        assertThat(context.getBean(I18nEnumUtils.class)).isNotNull();
        assertThat(context.getBean(EnumCodeValidator.class)).isNotNull();
        assertThat(context.getBean(EnumI18nController.class)).isNotNull();
    }

}