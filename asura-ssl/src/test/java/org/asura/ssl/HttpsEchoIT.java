package org.asura.ssl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * HTTPS 端到端测试：真的起一个 Tomcat，用真的 TLS 握手。
 *
 * <p>原测试用 {@code @SpringBootTest}（默认 MOCK 环境，<b>不起服务器</b>）去请求
 * {@code https://localhost:8443/echo}，必然 {@code Connection refused}——
 * 它测的不是"HTTPS 能不能用"，而是"这台机器上有没有人刚好在 8443 起服务"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HttpsEchoIT {

    @LocalServerPort
    private int port;

    /** 注入的是 RestConfig 里配了信任库的那个。 */
    @Autowired
    private RestTemplate restTemplate;

    private String url() {
        return "https://localhost:" + port + "/echo";
    }

    @Test
    @DisplayName("用信任库访问自签 HTTPS 服务，返回明文结果")
    void echoOverHttpsWithTrustStore() {
        assertEquals("hello ssl", restTemplate.getForObject(url(), String.class));
    }

    @Test
    @DisplayName("默认信任库不认自签证书，握手必须失败——否则说明校验被放过了")
    void defaultTrustStoreRejectsSelfSignedCertificate() {
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url())).GET().build();

        assertThrows(IOException.class,
                () -> client.send(request, HttpResponse.BodyHandlers.ofString()),
                "JDK 默认信任库不该认可自签证书；能通说明有人把证书校验关掉了");
    }
}
