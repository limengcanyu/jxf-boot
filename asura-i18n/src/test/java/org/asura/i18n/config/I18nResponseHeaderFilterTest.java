package org.asura.i18n.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 语言标记头。
 *
 * <p>这两条头只在"有缓存"的环境里才体现价值——本地 {@code curl} 有没有都一样，
 * 所以必须靠单测把三条路径（无 Vary / 有别的 Vary / 已有 Accept-Language）钉住，
 * 否则后面有人"简化"掉追加逻辑，测试还是绿的。
 */
class I18nResponseHeaderFilterTest {

    private final I18nResponseHeaderFilter filter =
            new I18nResponseHeaderFilter(new LangParameterLocaleResolver());

    @Test
    @DisplayName("没有 Vary 时设成 Accept-Language，并按 lang 参数给 Content-Language")
    void setsHeadersWhenAbsent() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/enum-desc");
        request.setParameter("lang", "zh-CN");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean chained = new AtomicBoolean();

        filter.doFilter(request, response, chain(chained));

        assertThat(response.getHeader(I18nResponseHeaderFilter.VARY_HEADER))
                .isEqualTo(I18nResponseHeaderFilter.ACCEPT_LANGUAGE_HEADER);
        assertThat(response.getHeader(I18nResponseHeaderFilter.CONTENT_LANGUAGE_HEADER)).isEqualTo("zh-CN");
        assertThat(chained).as("过滤器不能吞掉请求").isTrue();
    }

    @Test
    @DisplayName("Accept-Language 决定 Content-Language，没有头时是默认的 en")
    void contentLanguageFollowsAcceptLanguage() throws Exception {
        MockHttpServletRequest zh = new MockHttpServletRequest("GET", "/enum-desc");
        zh.addHeader("Accept-Language", "zh-CN,zh;q=0.9");
        MockHttpServletResponse zhResponse = new MockHttpServletResponse();
        filter.doFilter(zh, zhResponse, chain(new AtomicBoolean()));
        assertThat(zhResponse.getHeader(I18nResponseHeaderFilter.CONTENT_LANGUAGE_HEADER)).isEqualTo("zh-CN");

        MockHttpServletResponse noHeader = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET", "/enum-desc"), noHeader, chain(new AtomicBoolean()));
        assertThat(noHeader.getHeader(I18nResponseHeaderFilter.CONTENT_LANGUAGE_HEADER)).isEqualTo("en");
    }

    @Test
    @DisplayName("已有别的 Vary 时追加，不覆盖")
    void appendsToExistingVary() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setHeader(I18nResponseHeaderFilter.VARY_HEADER, "Accept-Encoding");

        filter.doFilter(new MockHttpServletRequest("GET", "/enum-desc"), response, chain(new AtomicBoolean()));

        assertThat(response.getHeader(I18nResponseHeaderFilter.VARY_HEADER))
                .isEqualTo("Accept-Encoding, Accept-Language");
    }

    @Test
    @DisplayName("已有 Accept-Language 的 Vary 不再重复追加（大小写不敏感）")
    void doesNotDuplicateAcceptLanguage() throws Exception {
        MockHttpServletResponse lower = new MockHttpServletResponse();
        lower.setHeader(I18nResponseHeaderFilter.VARY_HEADER, "accept-language, Accept-Encoding");
        filter.doFilter(new MockHttpServletRequest("GET", "/enum-desc"), lower, chain(new AtomicBoolean()));
        assertThat(lower.getHeader(I18nResponseHeaderFilter.VARY_HEADER))
                .isEqualTo("accept-language, Accept-Encoding");

        MockHttpServletResponse blank = new MockHttpServletResponse();
        blank.setHeader(I18nResponseHeaderFilter.VARY_HEADER, "   ");
        filter.doFilter(new MockHttpServletRequest("GET", "/enum-desc"), blank, chain(new AtomicBoolean()));
        assertThat(blank.getHeader(I18nResponseHeaderFilter.VARY_HEADER))
                .isEqualTo(I18nResponseHeaderFilter.ACCEPT_LANGUAGE_HEADER);
    }

    private static FilterChain chain(AtomicBoolean chained) {
        return (request, response) -> chained.set(true);
    }
}