package org.asura.i18n.controller;

import org.asura.i18n.enums.CommonErrorEnum;
import org.asura.i18n.exception.BusinessException;
import org.asura.i18n.service.AsyncI18nService;
import org.asura.i18n.support.I18nTestSupport;
import org.asura.i18n.utils.Result;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link EnumI18nController} 六个端点的单测。
 *
 * <p>直接 new 出来调方法：{@code @Async} 在没有代理时就是普通同步调用，
 * 正好能把"异步线程里怎么取文案"这段逻辑单独验证掉；HTTP 层的语言协商由 IT 兜。
 */
class EnumI18nControllerTest {

    private final EnumI18nController controller = new EnumI18nController(new AsyncI18nService());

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
    @DisplayName("/enum-desc 按当前 Locale 拼接两个枚举")
    void enumDescUsesCurrentLocale() {
        assertThat(controller.getEnumDesc().data()).isEqualTo("状态：Success | 类型：Payment");

        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));
        assertThat(controller.getEnumDesc().data()).isEqualTo("状态：成功 | 类型：支付");
    }

    @Test
    @DisplayName("/enum-desc-param 把三个请求参数填进占位符")
    void enumDescWithParamFillsPlaceholders() {
        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));

        assertThat(controller.getEnumDescWithParam("pay", "A1001", 99).data())
                .isEqualTo("操作pay成功，订单号：A1001 | 支付金额：99 元");
    }

    @Test
    @DisplayName("/enum-desc-list 返回全部状态枚举文案")
    void enumDescListReturnsAll() {
        List<String> list = controller.getEnumDescList().data();

        assertThat(list).hasSize(3).startsWith("Success", "Failed");
    }

    @Test
    @DisplayName("/enum-exception 抛出的 BusinessException 带的是 PARAM_ERROR")
    void enumExceptionCarriesErrorEnum() {
        assertThatThrownBy(controller::testException)
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorEnum()).isEqualTo(CommonErrorEnum.PARAM_ERROR));
    }

    @Test
    @DisplayName("/enum-desc-lang 只影响本次调用，不改当前请求的 Locale")
    void enumDescByLangIsScoped() {
        assertThat(controller.getEnumDescByLang("zh-CN").data()).startsWith("指定语言 zh_CN：失败");
        assertThat(controller.getEnumDescByLang("en").data()).startsWith("指定语言 en：Failed");
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
    }

    @Test
    @DisplayName("/enum-desc-lang 不传或传不认识的语言时用默认 en，不 NPE")
    void enumDescByLangFallsBackToDefault() {
        assertThat(controller.getEnumDescByLang(null).data()).startsWith("指定语言 en：Failed");
        assertThat(controller.getEnumDescByLang("ja").data()).startsWith("指定语言 en：Failed");
    }

    @Test
    @DisplayName("/enum-desc-async 在传入的 Locale 下取到对应文案")
    void enumDescAsyncKeepsLocale() {
        LocaleContextHolder.setLocale(Locale.of("zh", "CN"));

        String data = controller.getEnumDescAsync().data();

        assertThat(data).startsWith("异步线程返回：成功").contains("派发");
    }

    @Test
    @DisplayName("success 结构固定 200/success")
    void resultIsAlwaysSuccessShape() {
        Result<String> result = controller.getEnumDesc();

        assertThat(result.code()).isEqualTo(200);
        assertThat(result.msg()).isEqualTo("success");
    }

}