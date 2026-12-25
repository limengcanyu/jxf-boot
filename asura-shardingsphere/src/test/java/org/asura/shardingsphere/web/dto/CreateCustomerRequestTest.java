package org.asura.shardingsphere.web.dto;

import org.asura.shardingsphere.service.dto.CreateCustomerCommand;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 客户建档请求体 → 命令对象：字段必须逐项搬到位。
 */
class CreateCustomerRequestTest {

    @Test
    void toCommandCarriesBothFields() {
        CreateCustomerCommand command = new CreateCustomerRequest("张三", "13800000000").toCommand();

        assertThat(command).isNotNull();
        assertThat(command.name()).isEqualTo("张三");
        assertThat(command.mobile()).isEqualTo("13800000000");
    }
}