package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 创建订单。
 *
 * <p>原实现 {@code WorkflowClient.start(...)} 之后紧接着 {@code getResult(...)} 同步阻塞——
 * 而订单会停在"等风控审批 / 等退款确认"上最多 30 分钟，等于把 Tomcat 的工作线程钉死半小时，
 * 几个并发请求就能把线程池打满。改成<b>启动后立即返回 workflowId</b>，后续通过 signal 推进、
 * 通过 query/DB 查询状态，这也是 Temporal 的推荐用法。
 *
 * <p>本轮又补了两个"跑得通但账不对"的口子：
 * <ul>
 *   <li><b>插库成功、流程没起来会留下永久死单。</b>成功路径是"先落库、再启动工作流"，启动这一步需要
 *       Temporal 服务；服务抖一下，接口 500，库里却已经有一条 {@code CREATED}。之后任何重试都被
 *       "订单已存在"挡成 409，客户永远付不了款。现在重复下单会先向 Temporal 确认工作流<b>真的存在</b>，
 *       不存在就按库里金额补启动。</li>
 *   <li><b>金额精度与列宽。</b>{@code amount} 是 {@code double}、列是 {@code DECIMAL(10,2)}：
 *       88.555 按 88.555 扣款却在库里记成 88.56；1e9 超出列宽直接 500。现在统一用
 *       {@link BigDecimal} 规整到分，并挡在入库之前。</li>
 * </ul>
 */
@RestController
@RequestMapping("/orders")
public class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    /** {@code amount DECIMAL(10,2)} 能表示的最大值，超过就是 Data truncation → 500。 */
    static final BigDecimal MAX_AMOUNT = new BigDecimal("99999999.99");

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

        BigDecimal amount;
        try {
            amount = parseAmount(request.get("amount"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }

        String workflowId = "order-workflow-" + orderId;

        // 客户端超时重试 / 用户双击都会打到这里。order_id 有唯一索引，直接 insert 会抛
        // DuplicateKeyException → 500，还会让 Temporal 抛 WorkflowExecutionAlreadyStarted。
        OrderInfo existing = orderService.getByOrderId(orderId);
        if (existing != null) {
            return resumeExisting(existing, workflowId);
        }
        try {
            orderService.createOrder(orderId, amount.doubleValue());
        } catch (DuplicateKeyException e) {
            // 并发下单：两个请求同时查到"不存在"，唯一索引只让一个 insert 成功。
            // 输的那一方同样要走"工作流真的在吗"的判断，而不是无条件 409
            OrderInfo winner = orderService.getByOrderId(orderId);
            return winner == null
                    ? alreadyExists(orderId, workflowId)
                    : resumeExisting(winner, workflowId);
        }
        return startWorkflow(orderId, amount.doubleValue(), workflowId, false);
    }

    /**
     * 库里已有订单时的处理。
     *
     * <p>不能只看数据库就回 409：上次请求可能刚好在"记录已插入、工作流启动失败"之间断掉，
     * 那种订单没有任何流程在跑，状态永远停在 {@code CREATED}。这里向 Temporal 确认一次，
     * 工作流不在就用<b>库里已有的金额</b>补启动——金额以库为准，不改单。
     */
    private ResponseEntity<Map<String, Object>> resumeExisting(OrderInfo existing, String workflowId) {
        if (workflowExists(workflowId)) {
            return alreadyExists(existing.getOrderId(), workflowId);
        }
        log.warn("订单已落库但工作流不存在，按库里金额补启动：orderId={}，workflowId={}",
                existing.getOrderId(), workflowId);
        double amount = existing.getAmount() == null ? 0.0 : existing.getAmount();
        return startWorkflow(existing.getOrderId(), amount, workflowId, true);
    }

    /** 工作流是否还在 Temporal 里（运行中或已结束都算"在"）。 */
    private boolean workflowExists(String workflowId) {
        try {
            workflowClient.newUntypedWorkflowStub(workflowId).describe();
            return true;
        } catch (WorkflowNotFoundException e) {
            return false;
        }
    }

    private ResponseEntity<Map<String, Object>> startWorkflow(String orderId, double amount,
                                                              String workflowId, boolean resumed) {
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
        } catch (RuntimeException e) {
            // Temporal 不可用。记录已经落库了，必须让调用方知道"这单还没开始处理、可以重试"，
            // 而不是抛 500 让人以为没建单；重试会走 resumeExisting 补启动，不会变成 409 死单
            log.warn("订单工作流启动失败，orderId={}，workflowId={}", orderId, workflowId, e);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", "工作流服务暂不可用，请稍后重试；重试会为这单补启动流程");
            body.put("orderId", orderId);
            body.put("workflowId", workflowId);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }
        log.info("订单工作流已{}，orderId={}，workflowId={}", resumed ? "补启动" : "启动", orderId, workflowId);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("orderId", orderId);
        body.put("workflowId", workflowId);
        body.put("status", "ACCEPTED");
        // 补启动的响应要能和首次下单区分开：调用方据此知道库里那单之前没跑起来
        body.put("resumed", resumed);
        return ResponseEntity.accepted().body(body);
    }

    private ResponseEntity<Map<String, Object>> alreadyExists(String orderId, String workflowId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "订单已存在，未重复创建");
        body.put("orderId", orderId);
        body.put("workflowId", workflowId);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
    }

    /**
     * 把 JSON 里的金额解析成"分"精度。
     *
     * <p>{@code NaN} / {@code Infinity} 都是合法的 {@code double} 字面量，但 {@link BigDecimal}
     * 不接受，正好一起挡掉；负数等于反向给客户打钱，同样必须挡在入库之前。
     */
    static BigDecimal parseAmount(Object raw) {
        if (raw == null) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
        }
        BigDecimal value;
        try {
            value = new BigDecimal(raw.toString().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("amount 不是合法数字");
        }
        if (value.signum() < 0) {
            throw new IllegalArgumentException("amount 必须是非负的有限数字");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new IllegalArgumentException("amount 超过可存储上限 " + MAX_AMOUNT);
        }
        // 库里只有两位小数，扣款也必须用同一个数：否则 88.555 会按 88.555 扣、按 88.56 记账
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}