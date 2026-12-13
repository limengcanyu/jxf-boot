package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * 下单接口的参数校验，不启 Spring。
 *
 * <p>只覆盖"还没碰 Temporal 客户端"的分支：成功路径要 {@code WorkflowClient.start(workflow::processOrder, ...)}，
 * 它要求传入的是 Temporal 动态代理，mock 出来的对象过不去，那一段交给集成测试。
 */
class OrderControllerTest {

    private final OrderService orderService = mock(OrderService.class);
    private final OrderController controller = new OrderController(mock(WorkflowClient.class), orderService);

    @Test
    void missingOrderIdIs400() {
        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("amount", 10));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "orderId 不能为空");
    }

    @Test
    void blankOrderIdIs400() {
        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "   "));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void nonNumericAmountIs400NotCastFailure() {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", "o-1");
        body.put("amount", "十二块");

        ResponseEntity<Map<String, Object>> res = controller.createOrder(body);

        // 早先是 (Number) 强转 → ClassCastException → 500；现在应是明确的 400
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "amount 不是合法数字");
    }

    @Test
    void numericStringOrderIdIsAcceptedAsText() {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", 12345);   // JSON 里写成数字

        // 走到 workflowClient 会因为 stub 不是 Temporal 代理而抛异常，但至少不该在强转上炸
        assertThat(catchThrowableOfCreate(body)).isNotInstanceOf(ClassCastException.class);
    }

    private Throwable catchThrowableOfCreate(Map<String, Object> body) {
        try {
            controller.createOrder(body);
            return new IllegalStateException("没有抛异常");
        } catch (Throwable t) {
            return t;
        }
    }
}