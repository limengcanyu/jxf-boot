package org.asura.temporal;

import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 下单接口 + 落库，跑在 Testcontainers 起的真实 MySQL 上。
 *
 * <p>为什么这一层非要有集成测试：{@code OrderService} 用的是 {@code UpdateWrapper} 手写列名、
 * 实体上还有 {@code @TableField("`status`")} 这种带反引号的写法——参数绑定错一个字母，
 * mock 单测全绿、真库上却 500。只有让 MyBatis-Plus 真把 SQL 发下去，才知道写对没写对。
 *
 * <p>Temporal 客户端用 {@code @MockitoBean} 替掉：这里验的是"落库 + 启动工作流"这两步，
 * 工作流的真实语义由 {@code OrderWorkflowTest} 在 {@code TestWorkflowEnvironment} 里跑。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@AutoConfigureMockMvc
class OrderApiIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WorkflowClient workflowClient;

    @Test
    @DisplayName("下单：先落库再启动工作流，返回 202 与 workflowId")
    void createOrderPersistsAndStartsWorkflow() throws Exception {
        OrderWorkflow stub = org.mockito.Mockito.mock(OrderWorkflow.class);
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(stub);
        String orderId = uniqueOrderId();

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":88.5}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderId").value(orderId))
                .andExpect(jsonPath("$.workflowId").value("order-workflow-" + orderId))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // 工作流选项里的 workflowId 必须按订单号拼，否则同一个订单能起出两条流程
        ArgumentCaptor<WorkflowOptions> options = ArgumentCaptor.forClass(WorkflowOptions.class);
        verify(workflowClient).newWorkflowStub(eq(OrderWorkflow.class), options.capture());
        assertThat(options.getValue().getWorkflowId()).isEqualTo("order-workflow-" + orderId);
        assertThat(options.getValue().getTaskQueue()).isEqualTo(AsuraTemporalApplication.TASK_QUEUE);

        // 真实落库：CREATED 状态 + 金额按 DECIMAL(10,2) 存
        mockMvc.perform(get("/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(orderId))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.amount").value(88.5));
    }

    @Test
    @DisplayName("orderId 是数字也照样当字符串处理，不抛 ClassCastException")
    void numericOrderIdIsCoerced() throws Exception {
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(org.mockito.Mockito.mock(OrderWorkflow.class));
        String orderId = String.valueOf(System.nanoTime());

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + orderId + ",\"amount\":10}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.orderId").value(orderId));
    }

    @Test
    @DisplayName("amount 写成字符串也能解析；写不成数字就是 400，不落库")
    void amountIsParsedFromStringAndRejectedWhenInvalid() throws Exception {
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(org.mockito.Mockito.mock(OrderWorkflow.class));
        String orderId = uniqueOrderId();

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":\" 12.30 \"}"))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/orders/" + orderId))
                .andExpect(jsonPath("$.amount").value(12.3));

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + uniqueOrderId() + "\",\"amount\":\"abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("amount 不是合法数字"));
    }

    @Test
    @DisplayName("缺 orderId：400，且没有启动工作流")
    void missingOrderIdIsRejectedBeforeTouchingWorkflow() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("orderId 不能为空"));

        verify(workflowClient, org.mockito.Mockito.never())
                .newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class));
    }

    @Test
    @DisplayName("查不存在的订单返回 404（不是 200 + 空 body）")
    void unknownOrderReturns404() throws Exception {
        mockMvc.perform(get("/orders/no-such-order-" + UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    @DisplayName("重复下单：409 + 不重复落库 + 不重复启动工作流")
    void duplicateOrderIsConflictAndKeepsOriginalAmount() throws Exception {
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(org.mockito.Mockito.mock(OrderWorkflow.class));
        String orderId = uniqueOrderId();

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":88.5}"))
                .andExpect(status().isAccepted());

        // 409 的前提是"流程确实在跑"：控制器会 describe 一次确认
        when(workflowClient.newUntypedWorkflowStub("order-workflow-" + orderId))
                .thenReturn(org.mockito.Mockito.mock(io.temporal.client.WorkflowStub.class));

        // 客户端超时重试：第二次带的是不同金额，也不能改动已有订单
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":9999}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("订单已存在，未重复创建"))
                .andExpect(jsonPath("$.workflowId").value("order-workflow-" + orderId));

        mockMvc.perform(get("/orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(88.5));

        verify(workflowClient, org.mockito.Mockito.times(1))
                .newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class));
    }

    @Test
    @DisplayName("负数金额：400，不落库也不启动工作流")
    void negativeAmountIsRejectedBeforePersisting() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + uniqueOrderId() + "\",\"amount\":-1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("amount 必须是非负的有限数字"));

        verify(workflowClient, org.mockito.Mockito.never())
                .newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class));
    }

    @Test
    @DisplayName("金额按分四舍五入落库：88.555 存 88.56，扣款与记账用同一个数")
    void threeDecimalAmountIsRoundedBeforePersisting() throws Exception {
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(org.mockito.Mockito.mock(OrderWorkflow.class));
        String orderId = uniqueOrderId();

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":88.555}"))
                .andExpect(status().isAccepted());

        // 旧实现：DECIMAL(10,2) 自己四舍五入成 88.56，而 paymentClient 拿到的是 double 88.555
        mockMvc.perform(get("/orders/" + orderId))
                .andExpect(jsonPath("$.amount").value(88.56));
    }

    @Test
    @DisplayName("超过 DECIMAL(10,2) 上限的金额是 400，不是数据库报错 500")
    void amountAboveDecimalRangeIsRejectedBeforePersisting() throws Exception {
        String orderId = uniqueOrderId();

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":1000000000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("amount 超过可存储上限 99999999.99"));

        mockMvc.perform(get("/orders/" + orderId)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("库里有单但没有工作流：重试补启动，不是永远 409 死单")
    void persistedOrderWithoutRunningWorkflowIsResumed() throws Exception {
        when(workflowClient.newWorkflowStub(eq(OrderWorkflow.class), any(WorkflowOptions.class)))
                .thenReturn(org.mockito.Mockito.mock(OrderWorkflow.class));
        String orderId = uniqueOrderId();
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":66.6}"))
                .andExpect(status().isAccepted());

        // 复现实测现场：记录已落库，但 Temporal 里查不到这条流程
        io.temporal.client.WorkflowStub missing = org.mockito.Mockito.mock(io.temporal.client.WorkflowStub.class);
        when(missing.describe()).thenThrow(new io.temporal.client.WorkflowNotFoundException(
                io.temporal.api.common.v1.WorkflowExecution.newBuilder()
                        .setWorkflowId("order-workflow-" + orderId).build(),
                "workflow not found", null));
        when(workflowClient.newUntypedWorkflowStub("order-workflow-" + orderId)).thenReturn(missing);

        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"amount\":999}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.resumed").value(true));

        // 金额以库为准，重试带的 999 不能改单
        mockMvc.perform(get("/orders/" + orderId))
                .andExpect(jsonPath("$.amount").value(66.6));
    }

    private static String uniqueOrderId() {
        return "order-" + UUID.randomUUID();
    }
}