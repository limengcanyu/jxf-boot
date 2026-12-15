package org.asura.i18n;

import org.asura.i18n.config.LangParameterLocaleResolver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 语言解析规则：{@code lang} 参数 → {@code Accept-Language} → 默认 en。
 *
 * <p>这段逻辑原来藏在一个匿名内部类里，只能起服务用 curl 试，没法单测。
 * 抽成 {@link LangParameterLocaleResolver} 之后可以用 {@link MockHttpServletRequest} 精确覆盖。
 */
class LangParameterLocaleResolverTest {

    private final LangParameterLocaleResolver resolver = new LangParameterLocaleResolver();

    @Test
    @DisplayName("lang 参数优先级最高，写法可以是 zh-CN / zh_CN / zh")
    void langParameterWins() {
        assertThat(resolve("lang", "zh-CN", "Accept-Language", "en")).isEqualTo(Locale.of("zh", "CN"));
        assertThat(resolve("lang", "zh_CN", "Accept-Language", "en")).isEqualTo(Locale.of("zh", "CN"));
        assertThat(resolve("lang", "zh", null, null)).isEqualTo(Locale.of("zh", "CN"));
        assertThat(resolve("lang", "en-US", null, null)).isEqualTo(Locale.of("en"));
    }

    @Test
    @DisplayName("lang 参数不认识时退回 Accept-Language，而不是直接给默认值")
    void unsupportedLangFallsBackToHeader() {
        assertThat(resolve("lang", "ja", "Accept-Language", "zh-CN")).isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("Accept-Language 按顺序取第一个支持的语言")
    void acceptLanguagePicksFirstSupported() {
        assertThat(resolve(null, null, "Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8"))
                .isEqualTo(Locale.of("zh", "CN"));
        assertThat(resolve(null, null, "Accept-Language", "ja,zh;q=0.5"))
                .isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("q=0 表示明确不要，要跳过它继续找下一个")
    void zeroQualityIsSkipped() {
        assertThat(resolve(null, null, "Accept-Language", "zh-CN;q=0,en;q=0.9"))
                .isEqualTo(Locale.of("en"));
        assertThat(resolve(null, null, "Accept-Language", "zh;q=0.0,en-US"))
                .isEqualTo(Locale.of("en"));
    }

    @Test
    @DisplayName("什么都没写时用默认语言 en，不会拿到系统默认的中文")
    void defaultLocaleIsEnglish() {
        assertThat(resolve(null, null, null, null)).isEqualTo(LangParameterLocaleResolver.DEFAULT_LOCALE);
        assertThat(LangParameterLocaleResolver.DEFAULT_LOCALE).isEqualTo(Locale.of("en"));
    }

    @Test
    @DisplayName("parse 对空值和空白返回 null，调用方必须自己兜底")
    void parseReturnsNullForBlank() {
        assertThat(LangParameterLocaleResolver.parse(null)).isNull();
        assertThat(LangParameterLocaleResolver.parse("")).isNull();
        assertThat(LangParameterLocaleResolver.parse("   ")).isNull();
    }

    @Test
    @DisplayName("parse 只比语言部分，zh-TW 也落到 zh-CN（示例里没有繁体资源）")
    void parseComparesLanguageOnly() {
        assertThat(LangParameterLocaleResolver.parse("zh-TW")).isEqualTo(Locale.of("zh", "CN"));
        assertThat(LangParameterLocaleResolver.parse("ZH_cn")).isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("畸形 q 值不抛异常，当成没写")
    void malformedQualityDoesNotBlowUp() {
        assertThat(resolve(null, null, "Accept-Language", "zh-CN;q=abc,en"))
                .isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("Accept-Language 是空白串时等同于没写，回落默认 en")
    void blankHeaderFallsBackToDefault() {
        assertThat(resolve(null, null, "Accept-Language", "   "))
                .isEqualTo(LangParameterLocaleResolver.DEFAULT_LOCALE);
    }

    @Test
    @DisplayName("Accept-Language 里全是支持不了的语言时回落默认 en")
    void unsupportedHeaderFallsBackToDefault() {
        assertThat(resolve(null, null, "Accept-Language", "ja-JP,ko;q=0.8"))
                .isEqualTo(LangParameterLocaleResolver.DEFAULT_LOCALE);
    }

    @Test
    @DisplayName("分段里除 q= 以外的参数不影响匹配")
    void otherSegmentsAreIgnored() {
        assertThat(resolve(null, null, "Accept-Language", "zh-CN;level=1;charset=utf-8,en"))
                .isEqualTo(Locale.of("zh", "CN"));
    }

    @Test
    @DisplayName("setLocale 是空实现：不写 session 也不写 ThreadLocal")
    void setLocaleIsNoOp() {
        LocaleContextHolder.setLocale(Locale.ENGLISH);
        try {
            resolver.setLocale(new MockHttpServletRequest(), new MockHttpServletResponse(), Locale.of("zh", "CN"));

            assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.ENGLISH);
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    private Locale resolve(String paramName, String paramValue, String headerName, String headerValue) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (paramName != null) {
            request.setParameter(paramName, paramValue);
        }
        if (headerName != null) {
            request.addHeader(headerName, headerValue);
        }
        return resolver.resolveLocale(request);
    }}
