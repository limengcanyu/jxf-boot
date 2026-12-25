package org.asura.redis.repository;

import org.asura.redis.domain.Order;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderRepositoryTest {

    @Test
    @DisplayName("内置三条种子数据，按 id 能查到")
    void seedsAreQueryable() {
        OrderRepository repository = new OrderRepository(0);

        assertThat(repository.findById("O-1001")).get()
                .extracting(Order::amount).isEqualTo(new BigDecimal("128.00"));
        assertThat(repository.findById("O-1002").orElseThrow().status()).isEqualTo("CREATED");
        assertThat(repository.findById("O-1003").orElseThrow().userId()).isEqualTo("U-1");
    }

    @Test
    @DisplayName("不存在的 id 返回 empty，不抛异常——缓存层要据此写空值标记")
    void missingIdIsEmpty() {
        assertThat(new OrderRepository(0).findById("nope")).isEmpty();
    }

    @Test
    @DisplayName("每次查询都计数，reset 归零——IT 靠它判断缓存有没有挡住查询")
    void loadCountTracksQueries() {
        OrderRepository repository = new OrderRepository(0);

        repository.findById("O-1001");
        repository.findById("nope");
        assertThat(repository.loadCount()).isEqualTo(2);

        repository.resetLoadCount();
        assertThat(repository.loadCount()).isZero();
    }

    @Test
    @DisplayName("save 后能查到，覆盖同 id 旧值")
    void saveUpserts() {
        OrderRepository repository = new OrderRepository(0);
        Order order = new Order("O-9", "U-9", new BigDecimal("1.00"), "NEW", Instant.EPOCH);

        repository.save(order);

        assertThat(repository.findById("O-9")).contains(order);
    }

    @Test
    @DisplayName("配了延迟就真的等——模拟慢查询，IT 拿它放大缓存收益")
    void latencyIsApplied() {
        OrderRepository repository = new OrderRepository(1);

        assertThat(repository.findById("O-1001")).isPresent();
        assertThat(repository.loadCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("延迟配成 0 时不加任何等待：即使线程带着中断标记，也要正常返回而不是抛中断异常")
    void zeroLatencySkipsSleepEvenWhenInterrupted() {
        OrderRepository repository = new OrderRepository(0);
        try {
            Thread.currentThread().interrupt();

            assertThat(repository.findById("O-1001")).isPresent();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @DisplayName("线程中断时抛错并保留标记，不能把中断吞成一次正常返回")
    void interruptedLatencyThrows() {
        OrderRepository repository = new OrderRepository(5_000);
        Thread.currentThread().interrupt();

        assertThatThrownBy(() -> repository.findById("O-1001"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("中断");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
        Thread.interrupted();
    }
}
