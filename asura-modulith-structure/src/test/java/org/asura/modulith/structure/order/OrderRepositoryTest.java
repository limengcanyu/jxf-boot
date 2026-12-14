package org.asura.modulith.structure.order;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.KeyHolder;

import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单仓储的 SQL 拼装、主键回填与列映射（不连库）。
 *
 * <p>真库行为由 {@code OrderFlowIT} 验证；这里专门钉三件容易错的小事：
 * 自增主键取不到时必须显式失败（否则会拿 0 当订单号继续往下走）；
 * 列映射的字段顺序不能错位；结算 SQL 的 {@code status = 'PENDING'} 条件不能丢。
 */
class OrderRepositoryTest {

    private JdbcClient jdbc;
    private JdbcClient.StatementSpec spec;
    private OrderRepository repository;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcClient.class);
        spec = mock(JdbcClient.StatementSpec.class);
        when(jdbc.sql(anyString())).thenReturn(spec);
        when(spec.param(anyString(), any())).thenReturn(spec);
        repository = new OrderRepository(jdbc);
    }

    @Test
    @DisplayName("插入：四个参数绑定，自增主键从 KeyHolder 取回")
    void insertReturnsGeneratedKey() {
        when(spec.update(any(KeyHolder.class), any(String[].class))).thenAnswer(invocation -> {
            KeyHolder keyHolder = invocation.getArgument(0);
            keyHolder.getKeyList().add(new HashMap<>(Map.of("id", 42L)));
            return 1;
        });

        assertThat(repository.insert(1L, 2L, 3, OrderStatus.PENDING)).isEqualTo(42L);
        verify(spec).param("userId", 1L);
        verify(spec).param("productId", 2L);
        verify(spec).param("quantity", 3);
        verify(spec).param("status", "PENDING");
    }

    @Test
    @DisplayName("插入后拿不到主键：直接失败，不能返回 0 当订单号")
    void insertFailsWhenNoKeyReturned() {
        when(spec.update(any(KeyHolder.class), any(String[].class))).thenReturn(1);

        assertThatThrownBy(() -> repository.insert(1L, 2L, 3, OrderStatus.PENDING))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("自增主键");
    }

    @Test
    @DisplayName("查询：列映射到 OrderRecord，状态字符串转枚举")
    void findByIdMapsAllColumns() throws Exception {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<OrderRecord> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(any(RowMapper.class))).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.of(
                new OrderRecord(7L, 1L, 2L, 3, OrderStatus.REJECTED, "库存不足")));

        Optional<OrderRecord> record = repository.findById(7L);

        verify(spec).param("id", 7L);
        assertThat(record).isPresent();
        assertThat(record.get().status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(record.get().rejectReason()).isEqualTo("库存不足");
    }

    @Test
    @DisplayName("列映射本身：id/user_id/product_id/quantity/status/reject_reason 一一对上")
    void rowMapperReadsColumnsByName() throws Exception {
        @SuppressWarnings("unchecked")
        JdbcClient.MappedQuerySpec<OrderRecord> mapped = mock(JdbcClient.MappedQuerySpec.class);
        when(spec.query(any(RowMapper.class))).thenReturn(mapped);
        when(mapped.optional()).thenReturn(Optional.of(
                new OrderRecord(7L, 1L, 2L, 3, OrderStatus.PENDING, null)));

        repository.findById(7L);

        org.mockito.ArgumentCaptor<RowMapper<OrderRecord>> captor =
                org.mockito.ArgumentCaptor.forClass(RowMapper.class);
        verify(spec).query(captor.capture());

        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(7L);
        when(rs.getLong("user_id")).thenReturn(1L);
        when(rs.getLong("product_id")).thenReturn(2L);
        when(rs.getInt("quantity")).thenReturn(3);
        when(rs.getString("status")).thenReturn("CONFIRMED");
        when(rs.getString("reject_reason")).thenReturn(null);

        OrderRecord mappedRecord = captor.getValue().mapRow(rs, 0);

        assertThat(mappedRecord).isEqualTo(new OrderRecord(7L, 1L, 2L, 3, OrderStatus.CONFIRMED, null));
    }

    @Test
    @DisplayName("结算：只从 PENDING 更新，目标状态与拒绝原因都写进去")
    void settleOnlyTouchesPendingRows() {
        when(spec.update()).thenReturn(1);

        assertThat(repository.settle(7L, OrderStatus.REJECTED, "库存不足")).isEqualTo(1);
        verify(spec).param("status", "REJECTED");
        verify(spec).param("reason", "库存不足");
        verify(spec).param("id", 7L);
        verify(jdbc).sql(org.mockito.ArgumentMatchers.contains("status = 'PENDING'"));
    }

    @Test
    @DisplayName("重复投递：订单已不是 PENDING 时影响 0 行")
    void settleReturnsZeroForNonPendingOrders() {
        when(spec.update()).thenReturn(0);

        assertThat(repository.settle(7L, OrderStatus.CONFIRMED, null)).isZero();
    }
}