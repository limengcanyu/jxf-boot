package org.asura.security.testsupport;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 集成测试用的极简 HTTP 客户端。
 * <p>
 * 直接用 JDK 的 {@link HttpClient}：真实端口、真实过滤器链，401/403 这类结论
 * 只有走完整链路才有意义（MockMvc 不经过 servlet 容器对过滤器顺序的处理）。
 */
public final class SecurityTestClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final String baseUrl;

    public SecurityTestClient(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    public Result get(String path) {
        return get(path, null);
    }

    public Result get(String path, String bearerToken) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path)).GET(), bearerToken);
    }

    public Result post(String path, String jsonBody) {
        return post(path, jsonBody, null);
    }

    public Result post(String path, String jsonBody, String bearerToken) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8)), bearerToken);
    }

    public Result put(String path, String jsonBody, String bearerToken) {
        return send(HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8)), bearerToken);
    }

    /** 登录并取回 accessToken；失败时抛出带响应体的异常，便于定位。 */
    public String login(String username, String password) {
        Result result = post("/api/auth/login", """
                {"username":"%s","password":"%s"}""".formatted(username, password));
        if (result.status() != 200) {
            throw new IllegalStateException("登录失败 " + result.status() + " " + result.body());
        }
        return result.json().get("accessToken").asString();
    }

    public static String jsonBody(Map<String, ?> values) {
        StringBuilder builder = new StringBuilder("{");
        values.forEach((key, value) -> {
            if (builder.length() > 1) {
                builder.append(',');
            }
            builder.append('"').append(key).append("\":");
            builder.append(value instanceof Number || value instanceof Boolean
                    ? String.valueOf(value)
                    : '"' + String.valueOf(value) + '"');
        });
        return builder.append('}').toString();
    }

    public static Map<String, Object> body(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    private Result send(HttpRequest.Builder builder, String bearerToken) {
        if (bearerToken != null) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        try {
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return new Result(response.statusCode(), response.body(), response.headers());
        } catch (Exception e) {
            throw new IllegalStateException("请求失败", e);
        }
    }

    /**
     * 一次响应。
     *
     * @param status  状态码
     * @param body    响应体
     * @param headers 响应头
     */
    public record Result(int status, String body, java.net.http.HttpHeaders headers) {

        public JsonNode json() {
            return JSON.readTree(body);
        }

        public String header(String name) {
            return headers.firstValue(name).orElse(null);
        }

        public String contentType() {
            return header("Content-Type");
        }
    }
}