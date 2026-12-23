package org.asura.i18n;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 端到端：中英文切换、占位符、异常、异步线程。
 *
 * <p>这 7 个用例覆盖的正是原模块全部失效的地方——中文资源是问号、英文全靠兜底、
 * 切换语言不生效、异常永远英文、异步线程拿不到语言。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.active=dev")
class I18nEndpointsIT {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    @Test
    @DisplayName("不指定语言时默认英文")
    void defaultIsEnglish() {
        assertThat(body(get("/enum-desc", null)))
                .contains("\"data\":\"状态：Success | 类型：Payment\"");
    }

    @Test
    @DisplayName("?lang=zh-CN 真的能出中文")
    void langParameterReturnsChinese() {
        assertThat(body(get("/enum-desc?lang=zh-CN", null)))
                .contains("\"data\":\"状态：成功 | 类型：支付\"");
    }

    @Test
    @DisplayName("Accept-Language 也能切换，不需要 lang 参数")
    void acceptLanguageHeaderWorks() {
        String result = body(get("/enum-desc", "zh-CN,zh;q=0.9,en;q=0.8"));

        assertThat(result).contains("\"data\":\"状态：成功 | 类型：支付\"");
    }

    @Test
    @DisplayName("占位符按当前语言填充，且不出现 {} 残留")
    void placeholderIsFilled() {
        String zh = body(get("/enum-desc-param?operate=pay&orderNo=20260107001&amount=99&lang=zh-CN", null));

        assertThat(zh).contains("操作pay成功，订单号：20260107001 | 支付金额：99 元");
        assertThat(zh).doesNotContain("{0}", "{1}");

        assertThat(body(get("/enum-desc-param?operate=pay&orderNo=20260107001&amount=99&lang=en", null)))
                .contains("Operation pay succeeded, orderNo: 20260107001 | Payment amount: 99 USD");
    }

    @Test
    @DisplayName("批量取描述时每条都按当前语言")
    void descListUsesCurrentLocale() {
        String zh = body(get("/enum-desc-list?lang=zh-CN", null));

        assertThat(zh).contains("\"成功\"", "\"失败\"", "操作{0}成功，订单号：{1}");
        assertThat(zh).doesNotContain("Success", "Failed");
    }

    @Test
    @DisplayName("业务异常的提示跟随语言，且状态码取自错误枚举（参数错是 400，不是 500）")
    void exceptionMessageIsLocalized() {
        EntityExchangeResult<String> zh = get("/enum-exception?lang=zh-CN", null);
        assertThat(statusOf(zh)).isEqualTo(400);
        assertThat(body(zh)).contains("\"code\":400", "参数格式错误");

        EntityExchangeResult<String> en = get("/enum-exception?lang=en", null);
        assertThat(statusOf(en)).isEqualTo(400);
        assertThat(body(en)).contains("\"code\":400", "Parameter format error");
    }

    @Test
    @DisplayName("路径不存在是 404，文案跟着语言走，不是 500 系统繁忙")
    void unknownPathIsNotFound() {
        EntityExchangeResult<String> en = get("/no-such-path", null);
        assertThat(statusOf(en)).isEqualTo(404);
        assertThat(body(en)).contains("\"code\":404", "Path not found: /no-such-path");

        EntityExchangeResult<String> zh = get("/no-such-path", "zh-CN");
        assertThat(statusOf(zh)).isEqualTo(404);
        assertThat(body(zh)).contains("路径不存在：/no-such-path");
    }

    @Test
    @DisplayName("方法不支持是 405，且英文请求回英文（原来硬编码中文）")
    void methodNotAllowedIsLocalized() {
        EntityExchangeResult<String> en = client.method(HttpMethod.DELETE).uri("/enum-desc")
                .header(HttpHeaders.ACCEPT_LANGUAGE, "en")
                .exchange()
                .expectBody(String.class).returnResult();

        assertThat(en.getStatus().value()).isEqualTo(405);
        assertThat(body(en)).contains("\"code\":405", "Method not allowed: DELETE");
    }

    @Test
    @DisplayName("缺必填参数是 400 而不是 500，文案跟着语言走")
    void missingParameterIsBadRequest() {
        EntityExchangeResult<String> en = get("/enum-desc-param?operate=pay&orderNo=1", null);
        assertThat(statusOf(en)).isEqualTo(400);
        assertThat(body(en)).contains("\"code\":400", "Parameter format error");

        EntityExchangeResult<String> zh = get("/enum-desc-param?operate=pay&orderNo=1", "zh-CN");
        assertThat(statusOf(zh)).isEqualTo(400);
        assertThat(body(zh)).contains("\"code\":400", "参数格式错误");
    }

    @Test
    @DisplayName("lang 参数写畸形（-、--）不 500，退回 Accept-Language / 默认语言")
    void malformedLangParameterDoesNotFail() {
        EntityExchangeResult<String> dash = get("/enum-desc?lang=-", null);
        assertThat(dash.getStatus().is2xxSuccessful()).isTrue();
        assertThat(body(dash)).contains("\"data\":\"状态：Success | 类型：Payment\"");

        assertThat(body(get("/enum-desc?lang=--", "zh-CN"))).contains("\"data\":\"状态：成功 | 类型：支付\"");
    }

    @Test
    @DisplayName("Accept-Language 按 q 权重选语言，靠前的低权重不会赢")
    void acceptLanguageRespectsQualityWeight() {
        assertThat(body(get("/enum-desc", "en;q=0.1,zh-CN;q=0.9"))).contains("\"data\":\"状态：成功 | 类型：支付\"");
    }

    @Test
    @DisplayName("显式指定语言不影响请求本身，且确实用了指定语言")
    void explicitLocaleIsHonored() {
        assertThat(body(get("/enum-desc-lang?lang=zh-CN", null))).contains("指定语言 zh_CN：失败");
        assertThat(body(get("/enum-desc-lang?lang=en", null))).contains("指定语言 en：Failed");
        // 不传 lang 时走默认语言，不能 NPE（原来是 Locale.of(null) 直接炸）
        assertThat(body(get("/enum-desc-lang", null))).contains("指定语言 en：Failed");
    }

    @Test
    @DisplayName("每条响应都带 Vary: Accept-Language 与 Content-Language（含 404）")
    void responseDeclaresLanguageVariants() {
        // 同一个 URL 会返回不同语言，但中间层（浏览器缓存、nginx proxy_cache、CDN）只按 URL 做键。
        // 没有这两个头时，第一个中文客户端的响应会被缓存下来发给英文客户端——本地 curl 永远复现不出来
        EntityExchangeResult<String> zh = get("/enum-desc", "zh-CN");
        assertThat(zh.getResponseHeaders().getFirst(HttpHeaders.VARY)).contains("Accept-Language");
        assertThat(zh.getResponseHeaders().getFirst(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("zh-CN");

        EntityExchangeResult<String> en = get("/enum-desc", "en");
        assertThat(en.getResponseHeaders().getFirst(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("en");

        // 404 走的是 @ExceptionHandler，拦截器的 postHandle 根本不执行，所以必须是 Filter 干的活
        EntityExchangeResult<String> notFound = get("/no-such-path", "zh-CN");
        assertThat(statusOf(notFound)).isEqualTo(404);
        assertThat(notFound.getResponseHeaders().getFirst(HttpHeaders.VARY)).contains("Accept-Language");
        assertThat(notFound.getResponseHeaders().getFirst(HttpHeaders.CONTENT_LANGUAGE)).isEqualTo("zh-CN");
    }

    @Test
    @DisplayName("@Async 线程里也能取到正确语言的文案")
    void asyncThreadKeepsLocale() {
        assertThat(body(get("/enum-desc-async?lang=zh-CN", null))).contains("异步线程返回：成功");
        assertThat(body(get("/enum-desc-async?lang=en", null))).contains("异步线程返回：Success");
    }

    private EntityExchangeResult<String> get(String path, String acceptLanguage) {
        RestTestClient.RequestHeadersSpec<?> ready = client.get().uri(path);
        if (acceptLanguage != null) {
            ready = ready.header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
        }
        return ready.exchange().expectBody(String.class).returnResult();
    }

    private static int statusOf(EntityExchangeResult<String> response) {
        return response.getStatus().value();
    }

    /** 只看响应体：错误类接口已经是真实 4xx/5xx，客户端不会因为状态码抛异常。 */
    private static String body(EntityExchangeResult<String> response) {
        assertThat(response.getResponseBody()).isNotNull();
        return response.getResponseBody();
    }
}
