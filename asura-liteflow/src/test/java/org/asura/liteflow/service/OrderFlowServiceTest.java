package org.asura.liteflow.service;

import com.yomahub.liteflow.core.FlowExecutor;
import com.yomahub.liteflow.flow.LiteflowResponse;
import org.asura.liteflow.domain.OrderContext;
import org.asura.liteflow.exception.FlowExecutionException;
import org.asura.liteflow.exception.InsufficientStockException;
import org.asura.liteflow.exception.InvalidOrderException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 流程服务是"引擎与业务"的接缝：引擎返回成功要组装成结果，
 * 返回失败要区分"业务拒绝"（原样抛，400/409）和"链路炸了"（包成 500）。
 *
 * <p>这里 mock 掉引擎，只验接缝；真链路的行为由 `OrderFlowIT` 覆盖。</p>
 */
class OrderFlowServiceTest {

    private FlowExecutor flowExecutor;
    private OrderFlowService service;

    @BeforeEach
    void setUp() {
        flowExecutor = mock(FlowExecutor.class);
        service = new OrderFlowService(flowExecutor);
    }

    @Test
    @DisplayName("引擎成功：返回订单号、金额、执行轨迹、旁路失败与耗时，订单号带 SO- 前缀")
    void successBuildsResult() {
        when(flowExecutor.execute2Resp(eq(OrderFlowService.ORDER_PLACE_CHAIN), any(), any(Object[].class)))
                .thenAnswer(invocation -> {
                    // 模拟链上各节点写过上下文。第三个参数是 varargs，Mockito 取回来可能是
                    // 单值也可能是数组，这里两种都兼容，避免被版本差异绊住
                    Object raw = invocation.getRawArguments()[2];
                    OrderContext context = raw instanceof Object[] array
                            ? (OrderContext) array[0] : (OrderContext) raw;
                    context.setSkuName("机械键盘");
                    context.setOriginalAmount(new BigDecimal("300.00"));
                    context.applyDiscount(new BigDecimal("50.00"));
                    context.markExecuted("validate");
                    context.markExecuted("coupon");
                    // 旁路节点失败只记在上下文里，服务层必须把它带回结果
                    context.markBypassFailed("notify");
                    LiteflowResponse response = new LiteflowResponse();
                    response.setSuccess(true);
                    return response;
                });

        var result = service.place("SKU-1", 3, false, "SAVE50");

        assertThat(result.orderNo()).startsWith("SO-");
        assertThat(result.skuId()).isEqualTo("SKU-1");
        assertThat(result.skuName()).isEqualTo("机械键盘");
        assertThat(result.quantity()).isEqualTo(3);
        assertThat(result.originalAmount()).isEqualByComparingTo("300.00");
        assertThat(result.discountAmount()).isEqualByComparingTo("50.00");
        assertThat(result.payableAmount()).isEqualByComparingTo("250.00");
        assertThat(result.executedNodes()).containsExactly("validate", "coupon");
        assertThat(result.bypassFailures()).containsExactly("notify");
        assertThat(result.costMillis()).isGreaterThanOrEqualTo(0);
    }

    @Test
    @DisplayName("上下文以第三个参数传给引擎——传错位置组件就取不到同一个对象")
    void contextIsPassedToEngine() {
        when(flowExecutor.execute2Resp(anyString(), any(), any(Object[].class)))
                .thenReturn(successResponse());

        service.place("SKU-2", 1, true, null);

        ArgumentCaptor<Object[]> captor = ArgumentCaptor.forClass(Object[].class);
        verify(flowExecutor).execute2Resp(eq(OrderFlowService.ORDER_PLACE_CHAIN), eq(null), captor.capture());
        assertThat(captor.getValue()).hasSize(1);
        assertThat(captor.getValue()[0])
                .isInstanceOfSatisfying(OrderContext.class, context -> {
                    assertThat(context.getSkuId()).isEqualTo("SKU-2");
                    assertThat(context.getQuantity()).isEqualTo(1);
                    assertThat(context.isVip()).isTrue();
                });
    }

    @Test
    @DisplayName("业务异常原样抛出，状态码不能被抹成 500")
    void businessExceptionPassesThrough() {
        LiteflowResponse response = new LiteflowResponse();
        response.setSuccess(false);
        response.setCause(new InsufficientStockException("SKU-3", 5, 0));
        when(flowExecutor.execute2Resp(anyString(), any(), any(Object[].class))).thenReturn(response);

        assertThatThrownBy(() -> service.place("SKU-3", 5, false, null))
                .isInstanceOfSatisfying(InsufficientStockException.class,
                        ex -> assertThat(ex.getStatus().value()).isEqualTo(409));
    }

    @Test
    @DisplayName("非业务异常包成 500，并保留 cause 与链名：日志里要能看出是哪条链炸的")
    void unexpectedExceptionBecomes500() {
        LiteflowResponse response = new LiteflowResponse();
        response.setSuccess(false);
        response.setMessage("node execute error");
        response.setCause(new IllegalStateException("数据库连接池耗尽"));
        when(flowExecutor.execute2Resp(anyString(), any(), any(Object[].class))).thenReturn(response);

        assertThatThrownBy(() -> service.place("SKU-1", 1, false, null))
                .isInstanceOfSatisfying(FlowExecutionException.class, ex -> {
                    assertThat(ex.getStatus().value()).isEqualTo(500);
                    assertThat(ex.getMessage()).contains(OrderFlowService.ORDER_PLACE_CHAIN);
                    assertThat(ex.getCause()).hasMessage("数据库连接池耗尽");
                });
    }

    @Test
    @DisplayName("引擎失败但没给 cause 时也不能 NPE，同样包成 500")
    void missingCauseStillWraps() {
        LiteflowResponse response = new LiteflowResponse();
        response.setSuccess(false);
        when(flowExecutor.execute2Resp(anyString(), any(), any(Object[].class))).thenReturn(response);

        assertThatThrownBy(() -> service.place("SKU-1", 1, false, null))
                .isInstanceOf(FlowExecutionException.class);
    }

    @Test
    @DisplayName("业务参数错误也是原样抛（400），不能被当成链路故障")
    void invalidOrderIs400() {
        LiteflowResponse response = new LiteflowResponse();
        response.setSuccess(false);
        response.setCause(new InvalidOrderException("购买数量必须大于 0"));
        when(flowExecutor.execute2Resp(anyString(), any(), any(Object[].class))).thenReturn(response);

        assertThatThrownBy(() -> service.place("SKU-1", 0, false, null))
                .isInstanceOf(InvalidOrderException.class)
                .hasMessageContaining("大于 0");
    }

    private static LiteflowResponse successResponse() {
        LiteflowResponse response = new LiteflowResponse();
        response.setSuccess(true);
        return response;
    }
}
