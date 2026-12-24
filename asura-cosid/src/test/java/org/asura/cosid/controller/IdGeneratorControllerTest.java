package org.asura.cosid.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

import org.asura.cosid.controller.dto.BatchIdView;
import org.asura.cosid.controller.dto.IdView;
import org.asura.cosid.controller.dto.SlotView;
import org.asura.cosid.controller.dto.StrategyView;
import org.asura.cosid.service.IdGeneratorService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Controller 的单元测试：只验"端点 → Service"的委托与"没有槽位 → 404"这条分支。
 *
 * <p>这里不启 Spring、不发 HTTP：路由、JSON 形状、状态码落点由 IT（{@code IdEndpointsIT}）覆盖，
 * 单测的价值在于"接口少一个方法、参数名写错、返回值被吞掉"这类改动能在一秒内失败。
 */
class IdGeneratorControllerTest {

    private final IdGeneratorService service = mock(IdGeneratorService.class);

    private final IdGeneratorController controller = new IdGeneratorController(service);

    @Test
    @DisplayName("默认雪花号：直接返回 Service 的结果，不做二次加工")
    void snowflakeDelegatesToService() {
        IdView expected = new IdView(7L, "7");
        when(service.next()).thenReturn(expected);

        assertThat(controller.snowflake()).isSameAs(expected);
        verify(service).next();
    }

    @Test
    @DisplayName("批量取号：count 原样交给 Service 校验，Controller 不自己判区间")
    void batchPassesCountThrough() {
        BatchIdView expected = new BatchIdView(List.of(1L, 2L), List.of("1", "2"));
        when(service.batch(2)).thenReturn(expected);

        assertThat(controller.batch(2)).isSameAs(expected);
        verify(service).batch(2);
    }

    @Test
    @DisplayName("订单号：走 nextOrder，不是默认生成器")
    void orderUsesOrderGenerator() {
        IdView expected = new IdView(9L, "O-9");
        when(service.nextOrder()).thenReturn(expected);

        assertThat(controller.order()).isSameAs(expected);
        verify(service).nextOrder();
    }

    @Test
    @DisplayName("机器号：有租约时透传槽位")
    void machineReturnsLeaseWhenPresent() {
        SlotView slot = new SlotView("asura-cosid", 3, 7L, "host:1", 1_000L, 600L, 0L, 4_194_303L);
        when(service.slot()).thenReturn(Optional.of(slot));

        assertThat(controller.machine()).isSameAs(slot);
    }

    /**
     * 没有槽位时抛 {@code NoSuchElementException} 而不是返回空对象：
     * 由 {@code ApiExceptionHandler} 统一翻成 404，前端按"本部署未启用"分支处理。
     */
    @Test
    @DisplayName("机器号：没启用租约时抛 NoSuchElementException（→ 404）")
    void machineThrowsWhenLeaseAbsent() {
        when(service.slot()).thenReturn(Optional.empty());

        assertThatThrownBy(() -> controller.machine())
                .isInstanceOf(NoSuchElementException.class)
                .hasMessageContaining("没有启用租约机器号");
    }

    @Test
    @DisplayName("生成器自省：列表原样返回")
    void strategiesDelegatesToService() {
        List<StrategyView> expected = List.of(
                new StrategyView("default", "snowflake", "db", Map.of("epoch", "2024-01-01T00:00:00Z")));
        when(service.strategies()).thenReturn(expected);

        assertThat(controller.strategies()).isSameAs(expected);
    }
}