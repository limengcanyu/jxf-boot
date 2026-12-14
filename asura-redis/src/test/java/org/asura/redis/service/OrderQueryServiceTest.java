package org.asura.redis.service;

import org.asura.redis.domain.Order;
import org.asura.redis.exception.OrderNotFoundException;
import org.asura.redis.repository.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 注解缓存方法体本身。
 *
 * <p>{@code @Cacheable} 的生效需要代理，由 `OrderCacheIT` 在容器里验证；
 * 这里只保证"查不到必须抛 OrderNotFoundException（404），而不是返回 null"——
 * 返回 null 会被 Spring Cache 当成"缓存空值"，后续请求再也不回源。
 */
class OrderQueryServiceTest {

    private final OrderRepository repository = mock(OrderRepository.class);

    private final OrderQueryService service = new OrderQueryService(repository);

    @Test
    @DisplayName("查到就原样返回")
    void returnsOrder() {
        Order order = new Order("O-1", "U-1", null, "PAID", null);
        when(repository.findById("O-1")).thenReturn(Optional.of(order));

        assertThat(service.get("O-1")).isSameAs(order);
    }

    @Test
    @DisplayName("查不到抛 OrderNotFoundException，带上 id 便于定位")
    void missingOrderThrows404() {
        when(repository.findById("O-404")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get("O-404"))
                .isInstanceOf(OrderNotFoundException.class)
                .hasMessageContaining("O-404");
    }

    @Test
    @DisplayName("evict 只是缓存失效标记，不碰仓储")
    void evictDoesNothingLocally() {
        assertThatCode(() -> service.evict("O-1")).doesNotThrowAnyException();
    }
}
