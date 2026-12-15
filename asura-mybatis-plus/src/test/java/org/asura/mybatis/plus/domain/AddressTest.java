package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.exception.BadRequestException;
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
        assertThatThrownBy(() -> Address.create(1L, null, "13800138000", "地址"))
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

    @Test
    void detailMustNotBeBlank() {
        assertThatThrownBy(() -> Address.create(1L, "张三", "13800138000", " "))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("详细地址");
        assertThatThrownBy(() -> Address.create(1L, "张三", "13800138000", null))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("详细地址");
    }

    @Test
    void phoneMustBeDigitsOnly() {
        assertThatThrownBy(() -> Address.create(1L, "张三", "138-0013-8000", "地址"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("7~15");
        assertThatThrownBy(() -> Address.create(1L, "张三", null, "地址"))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("7~15");
    }

    @Test
    void createStartsWithNullIdAndKeepsFields() {
        Address address = Address.create(7L, "张三", "13800138000", "文三路 100 号");

        assertThat(address.id()).isNull();
        assertThat(address.receiver()).isEqualTo("张三");
        assertThat(address.phone()).isEqualTo("13800138000");
        assertThat(address.detail()).isEqualTo("文三路 100 号");
    }

    @Test
    void reconstructKeepsPersistedFields() {
        var created = java.time.LocalDateTime.of(2024, 5, 1, 10, 0);
        var updated = created.plusDays(2);

        Address address = Address.reconstruct(11L, 7L, "张三", "13800138000", "文三路 100 号", created, updated);

        assertThat(address.id()).isEqualTo(11L);
        assertThat(address.userId()).isEqualTo(7L);
        assertThat(address.createdAt()).isEqualTo(created);
        assertThat(address.updatedAt()).isEqualTo(updated);
    }
}
