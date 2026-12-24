package org.asura.modulith.structure.inventory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 库存仓储的 SQL 拼装与参数绑定（不连库）。
 *
 * <p>SQL 到底能不能在真库上跑由 {@code InventoryRepositoryIT} 负责；这里钉的是另一类错误：
 * 参数名写错（{@code :id} 绑成了 {@code :productId}）、返回值语义反了（影响 0 行当成成功）。
 */
class InventoryRepositoryTest {

    private JdbcClient jdbc;
    private JdbcClient.StatementSpec spec;
    private InventoryRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcClient.class);
        spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(anyString(), any())).thenReturn(spec);
        repository = new InventoryRepository(jdbc);
    }

    @Test
    @DisplayName("扣减：quantity 与 id 两个参数都绑上，返回影响行数")
    void decreaseBindsBothParameters() {
        when(spec.update()).thenReturn(1);

        assertThat(repository.decrease(1L, 3)).isEqualTo(1);
        verify(spec).param("quantity", 3);
        verify(spec).param("id", 1L);
    }

    @Test
    @DisplayName("扣减失败（库存不足/不存在）返回 0，由上层决定是缺货还是商品不存在")
    void decreaseReturnsZeroWhenNoRowMatched() {
        when(spec.update()).thenReturn(0);

        assertThat(repository.decrease(1L, 99)).isZero();
    }

    @Test
    @DisplayName("查库存：列映射成 Integer，查不到返回空 Optional")
    void findStockMapsOptional() {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<Integer> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(Integer.class)).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.of(5));

        assertThat(repository.findStock(1L)).contains(5);
    }

    @Test
    @DisplayName("查名称：查到时必须返回名字，返回空 Optional 会让拒绝原因写成「商品 null」")
    void findNameReturnsName() {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<String> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(String.class)).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.of("机械键盘"));

        assertThat(repository.findName(1L)).contains("机械键盘");
    }

    @Test
    @DisplayName("查名称：查不到返回空 Optional")
    void findNameMapsOptional() {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<String> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(String.class)).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.empty());

        assertThat(repository.findName(404L)).isEmpty();
    }
}