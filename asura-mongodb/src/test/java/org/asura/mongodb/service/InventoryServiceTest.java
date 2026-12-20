package org.asura.mongodb.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.asura.mongodb.domain.Product;
import org.asura.mongodb.exception.InsufficientStockException;
import org.asura.mongodb.exception.ProductNotFoundException;
import org.asura.mongodb.repository.ProductRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * 库存转移的<b>业务前置校验</b>。
 *
 * <p>真正的"扣了源、目标不存在 → 回滚"要靠副本集上的集成测试（{@code InventoryTransactionIT}），
 * 单测只能验证：非法入参在第一次写之前就被拦下、库存计算正确、失败时不会去写目标文档。
 */
class InventoryServiceTest {

    private final ProductRepository repository = mock(ProductRepository.class);
    private final InventoryService service = new InventoryService(repository);

    private static Product product(String id, int stock) {
        Product p = new Product("商品" + id, "分类", new BigDecimal("10.00"), stock, List.of());
        p.setId(id);
        return p;
    }

    @Test
    @DisplayName("数量 <= 0 直接拒绝，连查询都不做")
    void rejectsNonPositiveQuantity() {
        assertThatThrownBy(() -> service.transfer("a", "b", 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("数量");
        assertThatThrownBy(() -> service.transfer("a", "b", -1))
                .isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).findById(any());
    }

    @Test
    @DisplayName("源与目标相同直接拒：同文档先扣后加会撞乐观锁，或者白多一次写入")
    void rejectsSameSourceAndTarget() {
        assertThatThrownBy(() -> service.transfer("a", "a", 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不能相同");

        verify(repository, never()).findById(any());
        verify(repository, never()).save(any(Product.class));
    }

    @Test
    @DisplayName("目标库存相加溢出时抛异常回滚，不把库存写成负数")
    void rejectsOverflow() {
        Product from = product("a", 10);
        Product to = product("b", Integer.MAX_VALUE);
        when(repository.findById("a")).thenReturn(Optional.of(from));
        when(repository.findById("b")).thenReturn(Optional.of(to));

        assertThatThrownBy(() -> service.transfer("a", "b", 5))
                .isInstanceOf(ArithmeticException.class);

        assertThat(to.getStock()).isEqualTo(Integer.MAX_VALUE);
    }

    @Test
    @DisplayName("源商品不存在 → ProductNotFoundException（404 语义），不写任何文档")
    void rejectsMissingSource() {
        when(repository.findById("a")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.transfer("a", "b", 1))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("源商品不存在");

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("库存不足 → 抛异常且不扣减（消息里带可用数量，便于排查）")
    void rejectsInsufficientStock() {
        when(repository.findById("a")).thenReturn(Optional.of(product("a", 2)));

        assertThatThrownBy(() -> service.transfer("a", "b", 5))
                .isInstanceOf(InsufficientStockException.class)
                .hasMessageContaining("库存不足")
                .hasMessageContaining("2");

        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("目标不存在 → ProductNotFoundException（源已扣减，靠事务回滚；单测确认此时确实已经 save 过一次）")
    void targetMissingAfterSourceDeducted() {
        when(repository.findById("a")).thenReturn(Optional.of(product("a", 10)));
        when(repository.findById("b")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.transfer("a", "b", 3))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining("目标商品不存在");

        ArgumentCaptor<Product> saved = ArgumentCaptor.forClass(Product.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getId()).isEqualTo("a");
        assertThat(saved.getValue().getStock()).isEqualTo(7);
    }

    @Test
    @DisplayName("成功：源减目标加，两次 save 的库存都对")
    void transfersStock() {
        Product from = product("a", 10);
        Product to = product("b", 1);
        when(repository.findById("a")).thenReturn(Optional.of(from));
        when(repository.findById("b")).thenReturn(Optional.of(to));

        service.transfer("a", "b", 4);

        assertThat(from.getStock()).isEqualTo(6);
        assertThat(to.getStock()).isEqualTo(5);
        verify(repository, org.mockito.Mockito.times(2)).save(any(Product.class));
    }

    @Test
    @DisplayName("转移数量等于全部库存是允许的（边界不是“必须小于”）")
    void allowsTransferringEverything() {
        Product from = product("a", 3);
        Product to = product("b", 0);
        when(repository.findById("a")).thenReturn(Optional.of(from));
        when(repository.findById("b")).thenReturn(Optional.of(to));

        service.transfer("a", "b", 3);

        assertThat(from.getStock()).isZero();
        assertThat(to.getStock()).isEqualTo(3);
    }
}