package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.asura.kafka.domain.OrderEvent;
import org.asura.kafka.service.EventTracker;
import org.asura.kafka.service.OrderEventPublisher;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 真端口上的错误语义：400 / 404 / 405 / 406 / 415 / 202 各自落到该落的位置，且形状一致。
 *
 * <p>单测里 {@code standaloneSetup} 拼的 MockMvc 不经过 Spring 自己的
 * {@code ProblemDetailsExceptionHandler}、也没有容器 {@code /error} 兜底，
 * 所以"advice 优先级被顶掉""没接住的 4xx 落到 /error"这两类问题只有真端口能暴露。</p>
 *
 * <p>第二轮补的要点：{@code Accept: application/xml} 打 4xx 以前是空 body（错误响应自己协商不出来），
 * 415 以前落到 {@code /error}、body 里带整条堆栈（devtools 把 include-stacktrace 设成 always）。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ApiErrorSemanticsIT {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private final HttpClient http = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private OrderEventPublisher publisher;

    @Autowired
    private EventTracker tracker;

    /**
     * 一个实例一个连接池：原来每次调用都 {@code RestClient.builder()}，十个用例就是十个池且从不关闭
     * （体检项"测试卫生"拦的就是这个）。端口是 {@code @LocalServerPort} 注入的、字段初始化时还拿不到，
     * 所以客户端建在字段上、请求时用绝对 URL——{@link #url(String)} 负责拼。
     */
    private static final RestClient CLIENT = RestClient.builder()
            .defaultStatusHandler(status -> true, (request, response) -> {
                // 4xx/5xx 也要能拿到 body，不做异常转换
            })
            .build();

    private String url(String path) {
        return "http://127.0.0.1:" + port + path;
    }

    /** 需要精确控制 {@code Accept}/{@code Content-Type} 时用裸 HttpClient：RestClient 会把 406 提前处理掉。 */
    private HttpResponse<String> raw(String method, String path, String body, String contentType, String accept) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if (accept != null) {
            builder.header("Accept", accept);
        }
        builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        try {
            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException("请求失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("请求被中断", e);
        }
    }

    /** 四条共用断言：状态码、problem+json、中文标题、instance 指回请求路径。 */
    private JsonNode assertProblem(HttpResponse<String> response, int status, String title, String instance) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse(""))
                .as("错误响应必须是 application/problem+json")
                .startsWith("application/problem+json");
        JsonNode json = MAPPER.readTree(response.body());
        assertThat(json.get("title").asString()).isEqualTo(title);
        assertThat(json.get("type").asString()).isEqualTo("about:blank");
        assertThat(json.get("instance").asString()).isEqualTo(instance);
        return json;
    }

    @Test
    @DisplayName("缺必填字段 → 400，errors 里点名 itemName")
    void missingFieldIsBadRequest() {
        ResponseEntity<String> response = CLIENT.post()
                .uri(url("/api/order-events"))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity\":2,\"amount\":9.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("itemName").contains("参数校验失败");
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("字段类型不对（quantity 传字符串）→ 400 请求体无法解析，而不是 500")
    void typeMismatchIsBadRequest() {
        ResponseEntity<String> response = CLIENT.post()
                .uri(url("/api/order-events"))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"itemName\":\"键盘\",\"quantity\":\"abc\",\"amount\":9.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("请求体无法解析");
    }

    @Test
    @DisplayName("拼错字段名 → 400 并点名（改造前静默忽略，回 202 落一条 itemName=null 的事件）")
    void unknownFieldIsRejected() {
        ResponseEntity<String> response = CLIENT.post()
                .uri(url("/api/order-events"))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"itemNam\":\"键盘\",\"quantity\":1,\"amount\":9.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        JsonNode json = MAPPER.readTree(response.getBody());
        assertThat(json.get("title").asString()).isEqualTo("请求体无法解析");
        assertThat(json.get("field").asString()).isEqualTo("itemNam");
        assertThat(json.get("detail").asString()).isEqualTo("请求体包含未知字段：itemNam，请检查字段拼写");
    }

    @Test
    @DisplayName("空 body → 400，提示缺请求体（不再回控制器方法签名）")
    void emptyBodyIsBadRequest() {
        ResponseEntity<String> response = CLIENT.post()
                .uri(url("/api/order-events"))
                .contentType(MediaType.APPLICATION_JSON)
                .body("")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("缺少请求体").doesNotContain("OrderEventController");
    }

    @Test
    @DisplayName("路径写错 → 404「接口不存在」；方法写错 → 405 并列出支持的方法")
    void wrongPathAndMethodKeepTheirStatus() {
        JsonNode notFound = assertProblem(raw("GET", "/api/nope", null, null, null),
                404, "接口不存在", "/api/nope");
        assertThat(notFound.get("detail").asString()).contains("GET");

        JsonNode notAllowed = assertProblem(raw("PUT", "/api/order-events", "{}", "application/json", null),
                405, "请求方法不支持", "/api/order-events");
        assertThat(notAllowed.get("detail").asString()).contains("GET").contains("POST").contains("PUT");
        assertThat(notAllowed.get("supported").toString()).contains("POST");
    }

    @Test
    @DisplayName("未知路径 + Accept: text/html → 仍是 problem+json，不是错误页")
    void unknownPathForHtmlClient() {
        JsonNode json = assertProblem(raw("GET", "/api/nope", null, null, "text/html"),
                404, "接口不存在", "/api/nope");
        assertThat(json.has("timestamp")).as("不能退化成 /error 的默认错误体").isFalse();
    }

    @Test
    @DisplayName("Content-Type 不是 JSON → 415 problem+json，且绝不带堆栈（以前落到 /error 会带 trace）")
    void unsupportedContentTypeHasNoStackTrace() {
        HttpResponse<String> response = raw("POST", "/api/order-events", "x", "text/plain", null);

        JsonNode json = assertProblem(response, 415, "请求体类型不支持", "/api/order-events");
        assertThat(json.get("detail").asString()).contains("application/json");
        assertThat(json.has("trace")).as("错误体不能带堆栈").isFalse();
        assertThat(response.body()).doesNotContain("org.springframework").doesNotContain("at java.base");
    }

    @Test
    @DisplayName("Accept 满足不了 → 406 且 body 非空（以前是空 body）")
    void notAcceptableHasBody() {
        HttpResponse<String> response = raw("GET", "/api/order-events", null, null, "application/xml");

        JsonNode json = assertProblem(response, 406, "无法产出客户端要求的格式", "/api/order-events");
        assertThat(json.get("detail").asString()).contains("application/json");
        assertThat(response.body()).isNotBlank();
    }

    @Test
    @DisplayName("方法写错 + Accept: application/xml → 405 仍有完整 body")
    void wrongMethodForXmlClient() {
        HttpResponse<String> response = raw("PUT", "/api/order-events", "{}", "application/json", "application/xml");

        assertProblem(response, 405, "请求方法不支持", "/api/order-events");
        assertThat(response.body()).contains("该接口只支持");
    }

    @Test
    @DisplayName("正常下单 202，且事件真的被消费端处理")
    void acceptedOrderIsConsumed() {
        tracker.clear();
        String orderId = "it-error-semantics-" + BigDecimal.TEN;
        publisher.publish(new OrderEvent(orderId, "机械键盘", 1, new BigDecimal("9.90")));

        Wait.until(() -> tracker.processed().stream().anyMatch(e -> orderId.equals(e.orderId())),
                java.time.Duration.ofSeconds(30), "事件没有被消费");

        ResponseEntity<String> response = CLIENT.post()
                .uri(url("/api/order-events"))
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"orderId\":\"" + orderId + "-2\",\"itemName\":\"鼠标\",\"quantity\":1,\"amount\":19.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).contains(orderId + "-2");
    }
}