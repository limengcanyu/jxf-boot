package org.asura.it;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.stream.IntStream;
import java.util.stream.Collectors;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 两个"输入就能打穿"的端点的真实行为：裸流端点的大小上限、资源端点的越界与 SSRF。
 *
 * <p>为什么要在真容器上跑：{@code ResponseStatusException} → 413 是异常解析链的结果，
 * standalone MockMvc 里 {@code InputStream} 参数根本绑不进去（既有单测只能直接调方法），
 * 而 {@code file:} / {@code http:} 前缀的拦截点又在 controller 之后、走真实 {@code ResourceLoader}。
 * 只断言 service 抛了什么异常，证明不了"HTTP 上真的返回 400/413 而不是 500"。</p>
 *
 * <p>关掉双端口（{@code asura.http.enabled=false}）：这里只测主端口，顺带验证开关真的能关掉附加
 * connector——否则并行构建时两个应用抢 8082。</p>
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.ssl.enabled=false", "asura.http.enabled=false"})
class EndpointSafetyIT {

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    int port;

    @Test
    @DisplayName("裸文本流超过 1 MiB：HTTP 413，而不是把所有字节堆进堆里")
    void rejectsOversizedRawBody() throws Exception {
        String body = IntStream.range(0, 1024 * 1024 + 1).mapToObj(i -> "a").collect(Collectors.joining());

        HttpResponse<String> response = post("/okhttp/post/test/three", body);

        assertThat(response.statusCode()).isEqualTo(413);
    }

    @Test
    @DisplayName("裸文本流刚好 1 MiB：200，边界值不能误杀")
    void acceptsRawBodyAtLimit() throws Exception {
        String body = IntStream.range(0, 1024 * 1024).mapToObj(i -> "a").collect(Collectors.joining());

        HttpResponse<String> response = post("/okhttp/post/test/three", body);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).hasSize(1024 * 1024);
    }

    @Test
    @DisplayName("/resource/loader 不能靠 file: 前缀绕出根目录")
    void loaderFilePrefixStaysInsideRoot() {
        HttpResponse<String> response = get("/resource/loader?location=file:/etc/hosts");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("路径越界");
    }

    @Test
    @DisplayName("/resource/loader 不接受 http:，否则就是 SSRF")
    void loaderRejectsRemoteScheme() {
        HttpResponse<String> response = get("/resource/loader?location=http://127.0.0.1:9/x");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("不支持的资源协议");
    }

    @Test
    @DisplayName("/resource/loader 的 classpath: 正常可读")
    void loaderStillReadsClasspath() {
        HttpResponse<String> response = get("/resource/loader?location=classpath:client/ds.crt");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("BEGIN CERTIFICATE");
    }

    private String base() {
        return "http://localhost:" + port;
    }

    private HttpResponse<String> get(String path) {
        try {
            return client.send(HttpRequest.newBuilder(URI.create(base() + path)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("请求失败：" + path, e);
        }
    }

    private HttpResponse<String> post(String path, String body) {
        try {
            return client.send(HttpRequest.newBuilder(URI.create(base() + path))
                            .timeout(Duration.ofSeconds(20))
                            .header("Content-Type", "text/plain;charset=UTF-8")
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("请求失败：" + path, e);
        }
    }
}