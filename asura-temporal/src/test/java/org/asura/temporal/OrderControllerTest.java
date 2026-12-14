package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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

    @Test
    void successfulPathPersistsThenStartsWorkflowAndReturns202() {
        WorkflowClient client = mock(WorkflowClient.class);
        OrderWorkflow stub = mock(OrderWorkflow.class);
        when(client.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);
        OrderService service = mock(OrderService.class);
        OrderController unit = new OrderController(client, service);

        // amount 是 JSON 数字 → Number 分支
        ResponseEntity<Map<String, Object>> res = unit.createOrder(Map.of("orderId", "o-1", "amount", 12.3));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(res.getBody())
                .containsEntry("orderId", "o-1")
                .containsEntry("workflowId", "order-workflow-o-1")
                .containsEntry("status", "ACCEPTED");
        verify(service).createOrder("o-1", 12.3);
        // 工作流只"启动"不等待结果：进程内 start 会立刻调用 stub 上的方法
        verify(stub).processOrder("o-1", 12.3);
    }

    @Test
    void amountAsStringIsTrimmedAndParsed() {
        WorkflowClient client = mock(WorkflowClient.class);
        when(client.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(mock(OrderWorkflow.class));
        OrderService service = mock(OrderService.class);
        OrderController unit = new OrderController(client, service);

        ResponseEntity<Map<String, Object>> res = unit.createOrder(Map.of("orderId", "o-2", "amount", " 7.5 "));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(service).createOrder("o-2", 7.5);
    }

    @Test
    void missingAmountDefaultsToZero() {
        WorkflowClient client = mock(WorkflowClient.class);
        when(client.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(mock(OrderWorkflow.class));
        OrderService service = mock(OrderService.class);
        OrderController unit = new OrderController(client, service);

        ResponseEntity<Map<String, Object>> res = unit.createOrder(Map.of("orderId", "o-3"));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(service).createOrder("o-3", 0.0);
    }
}
