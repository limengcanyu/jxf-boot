package org.asura.mybatisplus.sharding.jdbc.service;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.repository.OrderRepository;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ShardTransactionServiceTest {

    private final OrderRepository orderRepository = mock(OrderRepository.class);

    @Test
    void writesBothShardsThenPropagatesTheFailure() {
        ShardTransactionService service = new ShardTransactionService(orderRepository);

        assertThatThrownBy(() -> service.placeAcrossDatabasesThenFail("SO-A", 41L, "SO-B", 42L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("模拟业务失败");

        // 两次写入都发给了分片层：回滚由 LOCAL 事务负责，服务本身不吞异常
        verify(orderRepository, times(2)).save(any(Order.class));
    }
}