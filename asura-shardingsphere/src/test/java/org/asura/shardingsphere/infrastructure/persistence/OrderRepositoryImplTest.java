package org.asura.shardingsphere.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.asura.shardingsphere.domain.Order;
import org.asura.shardingsphere.domain.OrderStatus;
import org.asura.shardingsphere.domain.PageResult;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.OrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderRepositoryImplTest {

    @Mock
    OrderMapper orderMapper;

    OrderRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        repository = new OrderRepositoryImpl(orderMapper);
    }

    @Test
    void saveInsertsThenMapsBackTheGeneratedId() {
        when(orderMapper.insert(any(OrderEntity.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, OrderEntity.class).setOrderId(11L);
            return 1;
        });

        Order saved = repository.save(Order.create("SO-1", 2L, new BigDecimal("3.00")));

        assertThat(saved.id()).isEqualTo(11L);
        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatus.CREATED.name());
    }

    @Test
    void findByIdToleratesMissingRow() {
        when(orderMapper.selectById(1L)).thenReturn(entity(1L));
        when(orderMapper.selectById(2L)).thenReturn(null);

        assertThat(repository.findById(1L)).map(Order::orderNo).hasValue("SO-1");
        assertThat(repository.findById(2L)).isEmpty();
    }

    @Test
    void findByOrderNoReturnsTheFirstBroadcastHit() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(1L), entity(2L)));

        assertThat(repository.findByOrderNo("SO-1")).map(Order::id).hasValue(1L);
    }

    @Test
    void findByOrderNoIsEmptyWhenNothingMatches() {
        when(orderMapper.selectList(any())).thenReturn(List.of());

        assertThat(repository.findByOrderNo("missing")).isEmpty();
    }

    @Test
    void findByUserIdMapsEveryRow() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(1L), entity(2L)));

        assertThat(repository.findByUserId(2L)).hasSize(2);
    }

    @Test
    void pageKeepsMergedTotalFromShardingLayer() {
        @SuppressWarnings("unchecked")
        Page<OrderEntity> page = mock(Page.class);
        when(page.getRecords()).thenReturn(List.of(entity(1L)));
        when(page.getTotal()).thenReturn(9L);
        when(page.getCurrent()).thenReturn(1L);
        when(page.getSize()).thenReturn(5L);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<Order> result = repository.page(1, 5);

        assertThat(result.total()).isEqualTo(9L);
        assertThat(result.pages()).isEqualTo(2L);
        assertThat(result.records()).hasSize(1);
    }

    @Test
    void countTreatsNullAsZeroAndPassesThroughNumbers() {
        when(orderMapper.selectCount(any())).thenReturn(null, 6L);

        assertThat(repository.count()).isZero();
        assertThat(repository.count()).isEqualTo(6L);
    }

    @Test
    void updateStatusOnlyPatchesTheStatusColumn() {
        repository.updateStatus(7L, OrderStatus.CANCELLED);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).update(captor.capture(), any());
        assertThat(captor.getValue().getStatus()).isEqualTo("CANCELLED");
        assertThat(captor.getValue().getOrderId()).isNull();
    }

    @Test
    void deleteByIdDelegates() {
        repository.deleteById(3L);

        verify(orderMapper).deleteById(eq(3L));
    }

    private static OrderEntity entity(Long id) {
        OrderEntity entity = new OrderEntity();
        entity.setOrderId(id);
        entity.setUserId(2L);
        entity.setOrderNo("SO-" + id);
        entity.setAmount(new BigDecimal("1.00"));
        entity.setStatus(OrderStatus.CREATED.name());
        entity.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        return entity;
    }
}
