package org.asura.shardingsphere.web.dto;

import org.asura.shardingsphere.service.dto.CreateAddressCommand;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 新增地址请求体 → 命令对象：userId 是分库键，必须原样带过去。
 */
class CreateAddressRequestTest {

    @Test
    void toCommandCarriesUserIdAndDetail() {
        CreateAddressCommand command = new CreateAddressRequest(7L, "杭州市西湖区某路 1 号").toCommand();

        assertThat(command).isNotNull();
        assertThat(command.userId()).isEqualTo(7L);
        assertThat(command.detail()).isEqualTo("杭州市西湖区某路 1 号");
    }
}