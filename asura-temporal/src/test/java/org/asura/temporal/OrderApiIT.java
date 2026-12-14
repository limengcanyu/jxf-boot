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
    @DisplayName("查不存在的订单返回 200 + 空 body（不是 500）")
    void unknownOrderReturnsEmpty() throws Exception {
        mockMvc.perform(get("/orders/no-such-order-" + UUID.randomUUID()))
                .andExpect(status().isOk())
                // controller 直接返回 null，body 为空而不是 "null" 字符串
                .andExpect(content().string(""));
    }

    private static String uniqueOrderId() {
        return "order-" + UUID.randomUUID();
    }
}