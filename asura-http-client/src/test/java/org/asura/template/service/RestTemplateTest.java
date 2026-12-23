package org.asura.template.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import java.util.HashMap;
import java.util.Map;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                // 主配置里给整个应用开了 HTTPS + 自签证书（classpath:server/dsstore.p12）。
                // HTTP 客户端默认受 JDK 信任库约束，不接受自签证书，会报
                // PKIX path building failed。测试只关心请求/响应语义，这里关掉 SSL 走明文。
                "server.ssl.enabled=false"
        })
public class RestTemplateTest {

    @LocalServerPort
    private int port;

    private RestTestClient client;

    @BeforeEach
    void setUp() {
        client = RestTestClient.bindToServer().baseUrl("http://localhost:" + port).build();
    }

    /** GET 并把 JSON 当裸 Map 取回：这里只是打印观察，不硬断言。 */
    private Map get(String path, Object... vars) {
        RestTestClient.RequestHeadersSpec<?> ready = client.get().uri(path, vars);
        return ready.exchange().expectBody(Map.class).returnResult().getResponseBody();
    }

    /** POST JSON 体，路径带占位符。 */
    private EntityExchangeResult<Map> post(String path, Object body, Object... vars) {
        return client.post().uri(path, vars).contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange().expectBody(Map.class).returnResult();
    }

    @Test
    public void test() {
        String url = "/template/getRequestParam?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map map = get(url, uriVariables);
        System.out.println(map);
    }

    @Test
    public void getRequestParamBody() {
        String url = "/template/getRequestParamBody?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map<String, Object> request = new HashMap<>(); // 请求body
        request.put("name", "alita");
        request.put("age", 300);

        Map map = post(url, request, uriVariables).getResponseBody();
        System.out.println(map);
    }

    @Test
    public void postForEntity() {
        String url = "/template/getRequestParamBody?id={id}" ; // 请求参数占位符

        Map<String, Object> uriVariables = new HashMap<>(); // 请求参数
        uriVariables.put("id", 1);

        Map<String, Object> request = new HashMap<>(); // 请求body
        request.put("name", "alita");
        request.put("age", 300);

        EntityExchangeResult<Map> responseEntity = post(url, request, uriVariables);
        System.out.println(responseEntity);
    }
}
