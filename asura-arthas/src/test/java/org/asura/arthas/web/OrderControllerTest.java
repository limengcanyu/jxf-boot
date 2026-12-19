package org.asura.arthas.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.asura.arthas.domain.Money;
import org.asura.arthas.domain.OrderLine;
import org.asura.arthas.domain.Quote;
import org.asura.arthas.service.PricingService;
import org.asura.arthas.web.dto.QuoteLineRequest;
import org.asura.arthas.web.dto.QuoteRequest;
import org.asura.arthas.web.dto.QuoteResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 报价入口：DTO → 领域对象 → 服务 → DTO 的两段转换。
 *
 * <p>两段映射各有一个"编译得过但钱不对"的错法：入参把分当成元、响应把分当成元。
 * 所以用例里让 {@code unitPriceCents = 1999}（分），断言传给服务的是
 * {@code Money(1999)}，回来的 {@code subtotalYuan} 是 {@code "19.99"}。
 */
class OrderControllerTest {

    private final PricingService pricingService = mock(PricingService.class);
    private final OrderController controller = new OrderController(pricingService);

    @Test
    @DisplayName("入参逐字段转成 OrderLine：sku 原样、分不换算、数量原样")
    void convertsRequestToOrderLines() {
        when(pricingService.quote(anyList())).thenReturn(
                new Quote(new Money(3998), 0, new Money(3998), 2));

        controller.quote(new QuoteRequest(List.of(new QuoteLineRequest("A-1", 1999L, 2))));

        ArgumentCaptor<List<OrderLine>> captor = ArgumentCaptor.captor();
        verify(pricingService).quote(captor.capture());
        assertThat(captor.getValue()).containsExactly(new OrderLine("A-1", new Money(1999), 2));
    }

    @Test
    @DisplayName("多行按顺序转换，不能被去重或合并")
    void keepsLineOrder() {
        when(pricingService.quote(anyList())).thenReturn(
                new Quote(new Money(6997), 15, new Money(5948), 5));

        controller.quote(new QuoteRequest(List.of(
                new QuoteLineRequest("A-1", 1999L, 3),
                new QuoteLineRequest("B-2", 500L, 2))));

        ArgumentCaptor<List<OrderLine>> captor = ArgumentCaptor.captor();
        verify(pricingService).quote(captor.capture());
        assertThat(captor.getValue()).extracting(OrderLine::sku).containsExactly("A-1", "B-2");
    }

    @Test
    @DisplayName("响应同时给分和元：前端不用自己除 100，也不会因浮点出 19.990000001")
    void exposesCentsAndYuan() {
        when(pricingService.quote(anyList())).thenReturn(
                new Quote(new Money(6997), 15, new Money(5948), 5));

        QuoteResponse response = controller.quote(new QuoteRequest(
                List.of(new QuoteLineRequest("A-1", 1999L, 3))));

        assertThat(response.subtotalCents()).isEqualTo(6997);
        assertThat(response.subtotalYuan()).isEqualTo("69.97");
        assertThat(response.discountPercent()).isEqualTo(15);
        assertThat(response.totalCents()).isEqualTo(5948);
        assertThat(response.totalYuan()).isEqualTo("59.48");
        assertThat(response.itemCount()).isEqualTo(5);
    }

    @Test
    @DisplayName("服务层拒绝的请求原样抛出，由 ApiExceptionHandler 翻 400")
    void letsDomainErrorsPropagate() {
        when(pricingService.quote(anyList())).thenThrow(new IllegalArgumentException("至少需要一行订单"));

        assertThatThrownBy(() -> controller.quote(new QuoteRequest(List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("至少需要一行");
    }
}