package org.asura.shardingsphere.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AddressTest {

    @Test
    void createLeavesIdNull() {
        Address address = Address.create(3L, "河南省南阳市宛城区 1 号");

        assertThat(address.id()).isNull();
        assertThat(address.userId()).isEqualTo(3L);
    }

    @Test
    void rejectsNonPositiveUserId() {
        assertThatThrownBy(() -> Address.create(0L, "路 1 号"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
        assertThatThrownBy(() -> Address.create(null, "路 1 号"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("用户 ID");
    }

    @Test
    void rejectsBlankDetail() {
        assertThatThrownBy(() -> Address.create(1L, " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("地址");
        assertThatThrownBy(() -> Address.create(1L, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("地址");
    }

    @Test
    void withIdOnlyReplacesIdentifier() {
        Address address = Address.create(2L, "路 2 号").withId(9L);

        assertThat(address.id()).isEqualTo(9L);
        assertThat(address.detail()).isEqualTo("路 2 号");
    }
}
