package org.asura.it;

import com.github.tomakehurst.wiremock.WireMockServer;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.asura.okhttp.util.OkHttpClientUtil;
import org.asura.template.config.RestTemplateConfig;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 真的把一个请求发出去：HTTP、自签 HTTPS、读超时、4xx 映射。
 *
 * <p>为什么必须真发：这个模块的卖点是"客户端怎么配"——{@code OkHttpClientUtil} 的超时、
 * 连接池、信任所有证书的 TrustManager，{@code RestTemplate} 的超时，全都是"配错了不报错、
 * 只在运行时表现异常"的东西。只断言属性等于某个值，验证不了配置有没有真的挂到请求链上；
 * 尤其"信任所有证书"，写错时唯一的症状是握手失败，而那要连着真实 HTTPS 才看得见。</p>
 *
 * <p>桩服务用 WireMock（进程内 Jetty，不依赖 Docker、不需要外网）。它自带一张自签证书，
 * 正好就是本模块声称支持的那个场景。</p>
 */
class HttpClientIT {

    private static WireMockServer server;

    @BeforeAll
    static void startStub() {
        server = new WireMockServer(options().dynamicPort().dynamicHttpsPort());
        server.start();
        server.stubFor(get(urlEqualTo("/hello"))
                .willReturn(aResponse().withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"msg\":\"hi\"}")));
        server.stubFor(get(urlEqualTo("/missing")).willReturn(aResponse().withStatus(404)));
        // 2 秒才回：给读超时用
        server.stubFor(get(urlEqualTo("/slow"))
                .willReturn(aResponse().withStatus(200).withBody("late").withFixedDelay(2000)));
    }

    @AfterAll
    static void stopStub() {
        server.stop();
    }

    @Test
    @DisplayName("HTTP 客户端能发出真实请求并读到响应体")
    void httpClientReachesServer() throws IOException {
        Request request = new Request.Builder().url("http://localhost:" + server.port() + "/hello").build();

        try (Response response = OkHttpClientUtil.getHttpClient().newCall(request).execute()) {
            assertThat(response.isSuccessful()).isTrue();
            assertThat(response.body().string()).contains("hi");
        }
    }

    @Test
    @DisplayName("信任所有证书的 HTTPS 客户端能连上自签证书服务；默认客户端连不上")
    void httpsClientTrustsSelfSignedCertificate() throws Exception {
        String url = "https://localhost:" + server.httpsPort() + "/hello";

        try (Response response = OkHttpClientUtil.getHttpsClient()
                .newCall(new Request.Builder().url(url).build()).execute()) {
            assertThat(response.isSuccessful()).isTrue();
            assertThat(response.body().string()).contains("hi");
        }

        // 反向钉住：同一个地址用默认客户端必须失败，否则说明桩服务根本没走握手，
        // 上面那条"信任自签证书"就白测了
        OkHttpClient defaultClient = new OkHttpClient();
        assertThatThrownBy(() -> {
            try (Response ignored = defaultClient.newCall(new Request.Builder().url(url).build()).execute()) {
                // 不会走到这里：自签证书会让握手失败
            }
        }).isInstanceOf(IOException.class);
    }

    @Test
    @DisplayName("读超时真的会掐断挂住的响应，而不是一直等")
    void readTimeoutAbortsHangingResponse() {
        OkHttpClient impatient = OkHttpClientUtil.getHttpClient().newBuilder()
                .readTimeout(300, TimeUnit.MILLISECONDS)
                .build();
        Request request = new Request.Builder().url("http://localhost:" + server.port() + "/slow").build();

        long start = System.nanoTime();
        assertThatThrownBy(() -> {
            try (Response ignored = impatient.newCall(request).execute()) {
                // 桩服务 2 秒后才回，300 毫秒就该放弃
            }
        }).isInstanceOf(IOException.class);
        long costMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(costMillis).isLessThan(2000);
    }

    @Test
    @DisplayName("RestTemplate 走真实请求：JSON 反序列化成 Map")
    void restTemplatePerformsGet() {
        RestTemplate template = RestTemplateConfig.build(Duration.ofSeconds(2), Duration.ofSeconds(2));

        @SuppressWarnings("unchecked")
        Map<String, Object> body = template.getForObject(
                "http://localhost:" + server.port() + "/hello", Map.class);

        assertThat(body).containsEntry("msg", "hi");
    }

    @Test
    @DisplayName("RestTemplate 的读超时生效：慢响应抛 ResourceAccessException 而不是干等")
    void restTemplateReadTimeoutFires() {
        RestTemplate template = RestTemplateConfig.build(Duration.ofSeconds(2), Duration.ofMillis(300));
        String url = "http://localhost:" + server.port() + "/slow";

        long start = System.nanoTime();
        assertThatThrownBy(() -> template.getForObject(url, String.class))
                .isInstanceOf(ResourceAccessException.class);
        long costMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(costMillis).isLessThan(2000);
    }

    @Test
    @DisplayName("4xx 走默认错误处理器抛 HttpClientErrorException，不会被当成正常响应")
    void restTemplateRaisesOnClientError() {
        RestTemplate template = RestTemplateConfig.build(Duration.ofSeconds(2), Duration.ofSeconds(2));
        String url = "http://localhost:" + server.port() + "/missing";

        assertThatThrownBy(() -> template.getForObject(url, String.class))
                .isInstanceOf(HttpClientErrorException.NotFound.class);
    }
}
