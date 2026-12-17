package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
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
        // 不强转：JSON 里 orderId 可能写成数字、amount 可能写成字符串，
        // 直接 (String)/(Number) 强转是 ClassCastException → 500，本该是 400
        Object rawOrderId = request.get("orderId");
        String orderId = rawOrderId == null ? null : rawOrderId.toString();
        if (orderId == null || orderId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "orderId 不能为空"));
        }

        double amount = 0.0;
        Object rawAmount = request.get("amount");
        if (rawAmount != null) {
            try {
                amount = rawAmount instanceof Number number
                        ? number.doubleValue()
                        : Double.parseDouble(rawAmount.toString().trim());
            } catch (NumberFormatException e) {
                return ResponseEntity.badRequest().body(Map.of("error", "amount 不是合法数字"));
            }
        }
        // NaN / Infinity 都是合法的 double 字面量（"NaN".parseDouble 不抛），但拿去比较和扣款毫无意义；
        // 负数金额等于反向给客户打钱，同样必须挡在入库之前
        if (!Double.isFinite(amount) || amount < 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "amount 必须是非负的有限数字"));
        }

        String workflowId = "order-workflow-" + orderId;

        // 客户端超时重试 / 用户双击都会打到这里。order_id 有唯一索引，直接 insert 会抛
        // DuplicateKeyException → 500，还会让 Temporal 抛 WorkflowExecutionAlreadyStarted。
        // 幂等语义是"第二个请求告诉我这单已经在处理"，所以返回 409 + 已有 workflowId。
        if (orderService.getByOrderId(orderId) != null) {
            return alreadyExists(orderId, workflowId);
        }
        try {
            orderService.createOrder(orderId, amount);
        } catch (DuplicateKeyException e) {
            // 并发下单：两个请求同时查到"不存在"，唯一索引只让一个 insert 成功
            return alreadyExists(orderId, workflowId);
        }

        OrderWorkflow workflow = workflowClient.newWorkflowStub(OrderWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue(AsuraTemporalApplication.TASK_QUEUE)
                        .setWorkflowId(workflowId)
                        .build());
        try {
            WorkflowClient.start(workflow::processOrder, orderId, amount);
        } catch (WorkflowExecutionAlreadyStarted e) {
            // 库里有记录但工作流也已在跑/已结束：同一个订单不能有第二条流程
            log.warn("订单工作流已存在，orderId={}，workflowId={}", orderId, workflowId);
            return alreadyExists(orderId, workflowId);
        }
        log.info("订单工作流已启动，orderId={}，workflowId={}", orderId, workflowId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("workflowId", workflowId);
        body.put("status", "ACCEPTED");
        return ResponseEntity.accepted().body(body);
    }

    private ResponseEntity<Map<String, Object>> alreadyExists(String orderId, String workflowId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "订单已存在，未重复创建");
        body.put("orderId", orderId);
        body.put("workflowId", workflowId);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }
}
