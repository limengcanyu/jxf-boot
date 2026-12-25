package org.asura.mybatisplus.sharding.jdbc.web.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.asura.mybatisplus.sharding.jdbc.service.dto.CreateOrderCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 请求 DTO 到命令对象的转换。
 *
 * <p>只有一次字段搬运，但它断了就是 500：控制器拿到的命令是 null 时，下一层要么 NPE、
 * 要么把一条空订单写进库。三个字段逐个断言，而不是只断"不返回 null"。</p>
 */
class CreateOrderRequestTest {

    @Test
    @DisplayName("三个字段原样搬进命令对象")
    void toCommandCarriesEveryField() {
        CreateOrderCommand command = new CreateOrderRequest("ORD-1", 42L, new BigDecimal("12.34")).toCommand();

        assertThat(command).isNotNull();
        assertThat(command.orderNo()).isEqualTo("ORD-1");
        assertThat(command.userId()).isEqualTo(42L);
        assertThat(command.amount()).isEqualByComparingTo("12.34");
    }
}
