package org.asura.shardingsphere.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerTest {

    @Test
    void acceptsElevenDigitMobile() {
        Customer customer = Customer.create("张三", "13800001234");

        assertThat(customer.id()).isNull();
        assertThat(customer.mobile()).isEqualTo("13800001234");
    }

    @Test
    void rejectsBlankName() {
        assertThatThrownBy(() -> Customer.create(" ", "13800001234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("姓名");
    }

    @Test
    void rejectsNullName() {
        assertThatThrownBy(() -> Customer.create(null, "13800001234"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("姓名");
    }

    @Test
    void rejectsMobileThatIsNotElevenDigits() {
        assertThatThrownBy(() -> Customer.create("张三", "1380000123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("手机号");
        assertThatThrownBy(() -> Customer.create("张三", "1380000123a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("手机号");
        assertThatThrownBy(() -> Customer.create("张三", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("手机号");
    }

    @Test
    void withIdKeepsPlainMobile() {
        Customer customer = Customer.create("李四", "13900002345").withId(7L);

        assertThat(customer.id()).isEqualTo(7L);
        assertThat(customer.mobile()).isEqualTo("13900002345");
    }
}
