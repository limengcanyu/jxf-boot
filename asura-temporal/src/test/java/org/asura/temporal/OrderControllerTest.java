package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 下单接口的参数校验，不启 Spring。
 *
 * <p>只覆盖"还没碰 Temporal 客户端"的分支：成功路径要 {@code WorkflowClient.start(workflow::processOrder, ...)}，
 * 它要求传入的是 Temporal 动态代理，mock 出来的对象过不去，那一段交给集成测试。
 */
class OrderControllerTest {

    private final WorkflowClient workflowClient = mock(WorkflowClient.class);

    private final OrderService orderService = mock(OrderService.class);

    private final OrderController controller = new OrderController(workflowClient, orderService);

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
    void negativeAmountIs400() {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", "o-neg");
        body.put("amount", -1);

        ResponseEntity<Map<String, Object>> res = controller.createOrder(body);

        // 负数金额等于反向给客户打钱，必须在入库和启动工作流之前挡掉
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "amount 必须是非负的有限数字");
        verifyNoInteractions(orderService);
    }

    @Test
    void notANumberAmountIs400() {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", "o-nan");
        body.put("amount", "NaN");

        // "NaN" 能被 Double.parseDouble 解析，是合法 double 字面量，但既不能入 DECIMAL 列
        // 也不能拿去扣款——现在连解析这一关都过不了
        ResponseEntity<Map<String, Object>> res = controller.createOrder(body);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error", "amount 不是合法数字");
        verifyNoInteractions(orderService);
    }

    @Test
    void amountAboveDecimalRangeIs400NotDatabaseError() {
        Map<String, Object> body = new HashMap<>();
        body.put("orderId", "o-huge");
        body.put("amount", 1_000_000_000L);

        // DECIMAL(10,2) 最大 99999999.99，超了 insert 会 Data truncation → 500；
        // 这是输入错误，必须在入库前变成 400
        ResponseEntity<Map<String, Object>> res = controller.createOrder(body);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(res.getBody()).containsEntry("error",
                "amount 超过可存储上限 99999999.99");
        verifyNoInteractions(orderService);
    }

    @Test
    void amountIsRoundedToCentsSoChargedAndStoredAgree() {
        assertThat(OrderController.parseAmount("88.555")).isEqualByComparingTo("88.56");
        assertThat(OrderController.parseAmount(0.1)).isEqualByComparingTo("0.10");
        // 0 不是负数：signum() 的边界写成 <= 会把零元单也拒掉
        assertThat(OrderController.parseAmount("0")).isEqualByComparingTo("0.00");
        assertThat(OrderController.parseAmount(null).scale()).isEqualTo(2);
        assertThat(OrderController.parseAmount("99999999.99")).isEqualByComparingTo("99999999.99");
    }

    @Test
    void existingOrderIs409AndWorkflowIsNotStarted() {
        when(orderService.getByOrderId("dup")).thenReturn(new OrderInfo());
        // 409 的前提是"流程真的在跑"：向 Temporal 确认一次，describe 成功才回 409
        when(workflowClient.newUntypedWorkflowStub("order-workflow-dup"))
                .thenReturn(org.mockito.Mockito.mock(io.temporal.client.WorkflowStub.class));

        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "dup", "amount", 10));

        // 客户端超时重试 / 用户双击：第二次必须得到明确的 409，而不是唯一索引炸出来的 500
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody())
                .containsEntry("error", "订单已存在，未重复创建")
                .containsEntry("workflowId", "order-workflow-dup");
        verify(orderService, never()).createOrder(anyString(), anyDouble());
        verify(workflowClient, never()).newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class));
    }

    @Test
    void orderPersistedButWorkflowMissingIsRestartedInsteadOfStuckIn409() {
        // 上一轮实测的现场：插库成功 → Temporal 不可用 → 接口 500，库里留 CREATED；
        // 服务恢复后再下同一单，旧实现一律 409，这单永远没人处理
        OrderInfo orphan = new OrderInfo();
        orphan.setOrderId("stuck");
        orphan.setAmount(50.0);
        when(orderService.getByOrderId("stuck")).thenReturn(orphan);
        io.temporal.client.WorkflowStub missing = org.mockito.Mockito.mock(io.temporal.client.WorkflowStub.class);
        when(workflowClient.newUntypedWorkflowStub("order-workflow-stuck")).thenReturn(missing);
        when(missing.describe()).thenThrow(workflowNotFound("order-workflow-stuck"));
        OrderWorkflow stub = mock(OrderWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);

        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "stuck", "amount", 999));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(res.getBody()).containsEntry("resumed", true);
        // 金额以库为准：重试时客户端可能带别的数字，不能改单
        verify(stub).processOrder("stuck", 50.0);
        verify(orderService, never()).createOrder(anyString(), anyDouble());
    }

    @Test
    void concurrentInsertLoserResumesTheWinnerOrder() {
        // 并发下单：输的一方查到"不存在"却插入失败，重新读到的 winner 也可能没有在跑的流程
        OrderInfo winner = new OrderInfo();
        winner.setOrderId("race2");
        winner.setAmount(null);   // 历史数据 / 字段没填：补启动按 0.0 处理，不能 NPE
        when(orderService.getByOrderId("race2")).thenReturn(null, winner);
        doThrow(new DuplicateKeyException("Duplicate entry 'race2'")).when(orderService).createOrder("race2", 10.0);
        io.temporal.client.WorkflowStub missing = org.mockito.Mockito.mock(io.temporal.client.WorkflowStub.class);
        when(workflowClient.newUntypedWorkflowStub("order-workflow-race2")).thenReturn(missing);
        when(missing.describe()).thenThrow(workflowNotFound("order-workflow-race2"));
        OrderWorkflow stub = mock(OrderWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);

        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "race2", "amount", 10));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        verify(stub).processOrder("race2", 0.0);
    }

    @Test
    void workflowStartFailureReturns503SoClientKnowsItCanRetry() {
        OrderWorkflow stub = mock(OrderWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);
        doThrow(new io.grpc.StatusRuntimeException(io.grpc.Status.UNAVAILABLE.withDescription("no server")))
                .when(stub).processOrder("o-down", 10.0);

        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "o-down", "amount", 10));

        // 记录已经落库，不能回 500 让调用方以为没建单；503 明说"稍后重试"
        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(res.getBody()).containsEntry("workflowId", "order-workflow-o-down");
    }

    @Test
    void concurrentDuplicateInsertBecomes409() {
        when(orderService.getByOrderId("race")).thenReturn(null);
        doThrow(new DuplicateKeyException("Duplicate entry 'race' for key 'order_id'"))
                .when(orderService).createOrder("race", 10.0);

        // 两个请求同时查到"不存在"，唯一索引只让一个成功，另一个也要收敛成 409
        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "race", "amount", 10));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        verifyNoInteractions(workflowClient);
    }

    @Test
    void workflowAlreadyStartedBecomes409() {
        OrderWorkflow stub = mock(OrderWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);
        // 库里的记录被人工清过、但 Temporal 里流程还在：insert 能过，start 会撞 ID 冲突
        doThrow(new WorkflowExecutionAlreadyStarted(
                WorkflowExecution.newBuilder().setWorkflowId("order-workflow-o-x").build(), "dup", null))
                .when(stub).processOrder("o-x", 10.0);

        ResponseEntity<Map<String, Object>> res = controller.createOrder(Map.of("orderId", "o-x", "amount", 10));

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).containsEntry("workflowId", "order-workflow-o-x");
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

    /** Temporal 的 describe 对不存在的 workflowId 抛的就是这个异常。 */
    private static io.temporal.client.WorkflowNotFoundException workflowNotFound(String workflowId) {
        return new io.temporal.client.WorkflowNotFoundException(
                WorkflowExecution.newBuilder().setWorkflowId(workflowId).build(),
                "workflow not found for ID: " + workflowId, null);
    }
}
