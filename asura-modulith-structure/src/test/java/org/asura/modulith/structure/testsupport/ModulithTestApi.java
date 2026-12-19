package org.asura.modulith.structure.testsupport;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 集成测试用的极简 HTTP 客户端。
 * <p>
 * 走真实端口而不是 MockMvc：下单返回 202、随后被事件异步改成 CONFIRMED，
 * 这个"先回 202 再变状态"的时序只有在真实 servlet 容器里才测得出来。
 */
public final class ModulithTestApi {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl;

    public ModulithTestApi(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    public Result get(String path) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET());
    }

    public Result post(String path, String jsonBody) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8)));
    }

    private Result send(HttpRequest.Builder builder) {
        try {
            HttpResponse<String> response = http.send(builder.timeout(Duration.ofSeconds(10)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String body = response.body();
            JsonNode json = body == null || body.isBlank() ? JSON.nullNode() : JSON.readTree(body);
            return new Result(response.statusCode(), json, body);
        } catch (Exception ex) {
            throw new IllegalStateException("请求失败：" + builder.build().uri(), ex);
        }
    }

    /**
     * @param status HTTP 状态码
     * @param body   解析后的响应体，空响应时为 null 节点
     * @param raw    原样响应体，断言错误文案时用
     */
    public record Result(int status, JsonNode body, String raw) {
    }
}
