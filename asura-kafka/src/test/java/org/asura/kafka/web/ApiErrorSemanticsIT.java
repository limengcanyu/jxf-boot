package org.asura.kafka.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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

/**
 * 真端口上的错误语义：400 / 404 / 405 / 202 各自落到该落的位置。
 *
 * <p>单测里 {@code standaloneSetup} 拼的 MockMvc 不会经过 Spring 自己的
 * {@code ProblemDetailsExceptionHandler}，所以"advice 优先级被顶掉"这类问题只有真端口能暴露，
 * 这一层不能省。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EmbeddedKafka(partitions = 3, bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ApiErrorSemanticsIT {

    @LocalServerPort
    private int port;

    @Autowired
    private OrderEventPublisher publisher;

    @Autowired
    private EventTracker tracker;

    private RestClient client() {
        return RestClient.builder()
                .baseUrl("http://127.0.0.1:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> {
                    // 4xx/5xx 也要能拿到 body，不做异常转换
                })
                .build();
    }

    @Test
    @DisplayName("缺必填字段 → 400，errors 里点名 itemName")
    void missingFieldIsBadRequest() {
        ResponseEntity<String> response = client().post()
                .uri("/api/order-events")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"quantity\":2,\"amount\":9.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("itemName").contains("参数校验失败");
    }

    @Test
    @DisplayName("字段类型不对（quantity 传字符串）→ 400 请求体无法解析，而不是 500")
    void typeMismatchIsBadRequest() {
        ResponseEntity<String> response = client().post()
                .uri("/api/order-events")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"itemName\":\"键盘\",\"quantity\":\"abc\",\"amount\":9.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("请求体无法解析");
    }

    @Test
    @DisplayName("空 body → 400，提示缺请求体")
    void emptyBodyIsBadRequest() {
        ResponseEntity<String> response = client().post()
                .uri("/api/order-events")
                .contentType(MediaType.APPLICATION_JSON)
                .body("")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("Required request body is missing");
    }

    @Test
    @DisplayName("路径写错 → 404，方法写错 → 405")
    void wrongPathAndMethodKeepTheirStatus() {
        ResponseEntity<String> notFound = client().get()
                .uri("/api/nope")
                .retrieve()
                .toEntity(String.class);
        ResponseEntity<String> notAllowed = client().put()
                .uri("/api/order-events")
                .retrieve()
                .toEntity(String.class);

        assertThat(notFound.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFound.getBody()).contains("资源不存在");
        assertThat(notAllowed.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(notAllowed.getBody()).contains("请求方法不支持");
    }

    @Test
    @DisplayName("正常下单 202，且事件真的被消费端处理")
    void acceptedOrderIsConsumed() {
        tracker.clear();
        String orderId = "it-error-semantics-" + BigDecimal.TEN;
        publisher.publish(new OrderEvent(orderId, "机械键盘", 1, new BigDecimal("9.90")));

        Wait.until(() -> tracker.processed().stream().anyMatch(e -> orderId.equals(e.orderId())),
                java.time.Duration.ofSeconds(30), "事件没有被消费");

        ResponseEntity<String> response = client().post()
                .uri("/api/order-events")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"orderId\":\"" + orderId + "-2\",\"itemName\":\"鼠标\",\"quantity\":1,\"amount\":19.9}")
                .retrieve()
                .toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getBody()).contains(orderId + "-2");
    }
}