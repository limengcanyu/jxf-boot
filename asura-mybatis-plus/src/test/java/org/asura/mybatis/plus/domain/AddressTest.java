package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.support.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddressTest {

    @Test
    void createRequiresOwnerAndValidPhone() {
        assertThatThrownBy(() -> Address.create(null, "张三", "13800138000", "地址"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("必须属于一个用户");
        assertThatThrownBy(() -> Address.create(1L, "张三", "abc", "地址"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("7~15");
        assertThatThrownBy(() -> Address.create(1L, " ", "13800138000", "地址"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("收货人");
    }

    @Test
    void createKeepsOwnerAndTimestamps() {
        Address address = Address.create(7L, "张三", "13800138000", "文三路 100 号");

        assertThat(address.userId()).isEqualTo(7L);
        assertThat(address.createdAt()).isNotNull();
        assertThat(address.createdAt()).isEqualTo(address.updatedAt());
    }
}
