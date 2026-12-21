package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;

import org.asura.mybatisplus.sharding.jdbc.domain.Order;
import org.asura.mybatisplus.sharding.jdbc.domain.OrderStatus;
import org.asura.mybatisplus.sharding.jdbc.domain.PageResult;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.converter.OrderConverter;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;
import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.mapper.OrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
        repository = new OrderRepositoryImpl(orderMapper, new OrderConverter());
    }

    @Test
    void saveWritesNullIdSoShardingLayerGeneratesIt() {
        when(orderMapper.insert(any(OrderEntity.class))).thenAnswer(invocation -> {
            // 模拟分片层把雪花 ID 回填到实体
            invocation.getArgument(0, OrderEntity.class).setId(7L);
            return 1;
        });

        Order saved = repository.save(Order.create("SO-1", 1L, new BigDecimal("1.00")));

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatus.CREATED.name());
        assertThat(saved.id()).isEqualTo(7L);
    }

    @Test
    void findByIdMapsEntityAndToleratesMissingRow() {
        when(orderMapper.selectById(7L)).thenReturn(entity(7L));
        when(orderMapper.selectById(8L)).thenReturn(null);

        assertThat(repository.findById(7L)).map(Order::orderNo).hasValue("SO-7");
        assertThat(repository.findById(8L)).isEmpty();
    }

    @Test
    void findByOrderNoIsBroadcastAndTakesTheFirstRow() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(7L)));

        Optional<Order> found = repository.findByOrderNo("SO-7");

        assertThat(found).isPresent();
        assertThat(found.get().userId()).isEqualTo(1L);
    }

    /**
     * 库里已有两条同单号时，{@code selectOne} 会抛 {@code TooManyResultsException}，
     * 于是这个单号之后每次下单都 500。改成取第一条后，重复数据退化成普通的"已存在"。
     */
    @Test
    void duplicateOrderNoRowsDoNotExplode() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(7L), entity(8L)));

        assertThat(repository.findByOrderNo("SO-7")).map(Order::id).hasValue(7L);
    }

    @Test
    void findByOrderNoReturnsEmptyWhenNobodyHasIt() {
        when(orderMapper.selectList(any())).thenReturn(List.of());

        assertThat(repository.findByOrderNo("SO-404")).isEmpty();
    }

    @Test
    void listQueriesMapEveryRow() {
        when(orderMapper.selectList(any())).thenReturn(List.of(entity(7L), entity(8L)));

        assertThat(repository.findByUserId(1L)).hasSize(2);
        assertThat(repository.findAll()).hasSize(2);
    }

    @Test
    void pagePassesThroughShardMergedTotal() {
        @SuppressWarnings("unchecked")
        Page<OrderEntity> page = mock(Page.class);
        when(page.getRecords()).thenReturn(List.of(entity(7L)));
        when(page.getTotal()).thenReturn(11L);
        when(page.getCurrent()).thenReturn(2L);
        when(page.getSize()).thenReturn(10L);
        when(orderMapper.selectPage(any(), any())).thenReturn(page);

        PageResult<Order> result = repository.page(2, 10);

        assertThat(result.total()).isEqualTo(11L);
        assertThat(result.records()).hasSize(1);
        assertThat(result.pages()).isEqualTo(2L);
    }

    @Test
    void countTreatsNullAsZero() {
        when(orderMapper.selectCount(any())).thenReturn(null);
        assertThat(repository.count()).isZero();
    }

    @Test
    void countReturnsMapperTotal() {
        when(orderMapper.selectCount(any())).thenReturn(5L);
        assertThat(repository.count()).isEqualTo(5L);
    }

    @Test
    void updateStatusOnlyPatchesIdAndStatus() {
        when(orderMapper.updateById(any(OrderEntity.class))).thenReturn(1);

        assertThat(repository.updateStatus(7L, "CANCELLED")).isEqualTo(1);

        ArgumentCaptor<OrderEntity> captor = ArgumentCaptor.forClass(OrderEntity.class);
        verify(orderMapper).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(7L);
        assertThat(captor.getValue().getStatus()).isEqualTo("CANCELLED");
        assertThat(captor.getValue().getOrderNo()).isNull();
    }

    private static OrderEntity entity(Long id) {
        OrderEntity entity = new OrderEntity();
        entity.setId(id);
        entity.setOrderNo("SO-" + id);
        entity.setUserId(1L);
        entity.setAmount(new BigDecimal("1.00"));
        entity.setStatus(OrderStatus.CREATED.name());
        entity.setCreatedAt(Instant.EPOCH);
        return entity;
    }
}