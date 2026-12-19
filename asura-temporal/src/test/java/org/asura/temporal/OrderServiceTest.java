package org.asura.temporal;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单落库，不启 Spring、不连库。
 *
 * <p>重点钉 updateStatus 的列清单：改成 {@code UpdateWrapper} 只 SET 需要的列，就是怕
 * "塞一个只填了两个字段的实体去 update"那种写法在实体加字段后误清库。所以这里断言
 * 没传 reason 时 SQL 里不能出现 reason。
 */
class OrderServiceTest {

    private final OrderInfoMapper mapper = mock(OrderInfoMapper.class);
    private final OrderService service = new OrderService(mapper);

    @Test
    @DisplayName("创建订单：状态 CREATED，两个时间都填上")
    void createOrderWritesCreatedStatus() {
        service.createOrder("o-1", 88.5);

        ArgumentCaptor<OrderInfo> captor = ArgumentCaptor.forClass(OrderInfo.class);
        verify(mapper).insert(captor.capture());
        OrderInfo saved = captor.getValue();
        assertThat(saved.getOrderId()).isEqualTo("o-1");
        assertThat(saved.getAmount()).isEqualTo(88.5);
        assertThat(saved.getStatus()).isEqualTo("CREATED");
        assertThat(saved.getCreateTime()).isNotNull();
        assertThat(saved.getUpdateTime()).isNotNull();
    }

    @Test
    @DisplayName("只改状态：SET 里只有 status 和 update_time，不带 reason")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void updateStatusSetsOnlyTwoColumns() {
        service.updateStatus("o-1", "PAID");

        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        String sqlSet = ((com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<?>) captor.getValue()).getSqlSet();
        assertThat(sqlSet).contains("status").contains("update_time").doesNotContain("reason");
    }

    @Test
    @DisplayName("带原因改状态：reason 也进 SET，失败原因要留下来可供排查")
    @SuppressWarnings({"unchecked", "rawtypes"})
    void updateStatusWithReasonAddsColumn() {
        service.updateStatus("o-1", "FAILED", "风控拒绝");

        ArgumentCaptor<Wrapper> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(mapper).update(isNull(), captor.capture());
        var wrapper = (com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<?>) captor.getValue();
        assertThat(wrapper.getSqlSet()).contains("status").contains("update_time").contains("reason");
        assertThat(wrapper.getParamNameValuePairs().values()).contains("FAILED").contains("风控拒绝");
    }

    @Test
    @DisplayName("按订单号查询直接透传 mapper 的结果（含 null）")
    void getByOrderIdDelegates() {
        OrderInfo info = new OrderInfo();
        info.setOrderId("o-1");
        when(mapper.selectOne(org.mockito.ArgumentMatchers.<Wrapper<OrderInfo>>any())).thenReturn(info);

        assertThat(service.getByOrderId("o-1")).isSameAs(info);
        when(mapper.selectOne(org.mockito.ArgumentMatchers.<Wrapper<OrderInfo>>any())).thenReturn(null);
        assertThat(service.getByOrderId("nope")).isNull();
    }
}