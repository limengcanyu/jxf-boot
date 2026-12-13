package org.asura.shardingsphere.infrastructure.persistence;

import java.util.List;

import org.asura.shardingsphere.domain.OrderItem;
import org.asura.shardingsphere.infrastructure.persistence.entity.OrderItemEntity;
import org.asura.shardingsphere.infrastructure.persistence.mapper.OrderItemMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderItemRepositoryImplTest {

    @Mock
    OrderItemMapper orderItemMapper;

    OrderItemRepositoryImpl repository;

    @BeforeEach
    void setUp() {
        repository = new OrderItemRepositoryImpl(orderItemMapper);
    }

    @Test
    void saveMapsGeneratedIdBack() {
        when(orderItemMapper.insert(any(OrderItemEntity.class))).thenAnswer(invocation -> {
            invocation.getArgument(0, OrderItemEntity.class).setOrderItemId(8L);
            return 1;
        });

        OrderItem saved = repository.save(OrderItem.create(1L, 2L, "键盘", 2));

        assertThat(saved.id()).isEqualTo(8L);
    }

    @Test
    void findByOrderIdMapsEveryRow() {
        OrderItemEntity entity = new OrderItemEntity();
        entity.setOrderItemId(1L);
        entity.setOrderId(9L);
        entity.setUserId(2L);
        entity.setProductName("键盘");
        entity.setQuantity(2);
        when(orderItemMapper.selectList(any())).thenReturn(List.of(entity));

        assertThat(repository.findByOrderId(9L)).singleElement().extracting(OrderItem::productName).isEqualTo("键盘");
    }

    @Test
    void countTreatsNullAsZero() {
        when(orderItemMapper.selectCount(any())).thenReturn(null, 3L);

        assertThat(repository.count()).isZero();
        assertThat(repository.count()).isEqualTo(3L);
    }
}
