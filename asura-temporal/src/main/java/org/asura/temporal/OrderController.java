package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 创建订单。
 *
 * <p>原实现 {@code WorkflowClient.start(...)} 之后紧接着 {@code getResult(...)} 同步阻塞——
 * 而订单会停在"等风控审批 / 等退款确认"上最多 30 分钟，等于把 Tomcat 的工作线程钉死半小时，
 * 几个并发请求就能把线程池打满。改成<b>启动后立即返回 workflowId</b>，后续通过 signal 推进、
 * 通过 query/DB 查询状态，这也是 Temporal 的推荐用法。
 */
@RestController
@RequestMapping("/orders")
public class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    private final WorkflowClient workflowClient;

    private final OrderService orderService;

    public OrderController(WorkflowClient workflowClient, OrderService orderService) {
        this.workflowClient = workflowClient;
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> createOrder(@RequestBody Map<String, Object> request) {
        String orderId = (String) request.get("orderId");
        if (orderId == null || orderId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "orderId 不能为空"));
        }
        double amount = request.containsKey("amount") ? ((Number) request.get("amount")).doubleValue() : 0.0;

        orderService.createOrder(orderId, amount);

        String workflowId = "order-workflow-" + orderId;
        OrderWorkflow workflow = workflowClient.newWorkflowStub(OrderWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue(AsuraTemporalApplication.TASK_QUEUE)
                        .setWorkflowId(workflowId)
                        .build());
        WorkflowClient.start(workflow::processOrder, orderId, amount);
        log.info("订单工作流已启动，orderId={}，workflowId={}", orderId, workflowId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("workflowId", workflowId);
        body.put("status", "ACCEPTED");
        return ResponseEntity.accepted().body(body);
    }
}
