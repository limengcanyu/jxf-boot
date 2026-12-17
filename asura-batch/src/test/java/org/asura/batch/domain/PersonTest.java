package org.asura.batch.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 领域不变式。校验放在构造里，所以"脏行在读入阶段被拦下"这件事本身也在这里钉住。
 */
class PersonTest {

    @Test
    void keepsWellFormedPerson() {
        Person person = new Person("Jill", "Doe", 24);

        assertThat(person.firstName()).isEqualTo("Jill");
        assertThat(person.lastName()).isEqualTo("Doe");
        assertThat(person.age()).isEqualTo(24);
    }

    @Test
    void rejectsBlankFirstName() {
        assertThatThrownBy(() -> new Person(" ", "Doe", 24))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("firstName");
        assertThatThrownBy(() -> new Person(null, "Doe", 24))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsBlankLastName() {
        assertThatThrownBy(() -> new Person("Jill", "", 24))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lastName");
        assertThatThrownBy(() -> new Person("Jill", null, 24))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("lastName");
    }

    @Test
    void rejectsOutOfRangeAge() {
        assertThatThrownBy(() -> new Person("Jill", "Doe", -5))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("年龄");
        assertThatThrownBy(() -> new Person("Jill", "Doe", 151))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("年龄");
    }

    @Test
    void acceptsBoundaryAges() {
        assertThat(new Person("Jill", "Doe", 0).age()).isZero();
        assertThat(new Person("Jill", "Doe", 150).age()).isEqualTo(150);
    }
}
