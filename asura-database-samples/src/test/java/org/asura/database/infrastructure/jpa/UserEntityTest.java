package org.asura.database.infrastructure.jpa;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * JPA 要求一个无参构造（protected 即可），字段由 Hibernate 反射填充。
 */
class UserEntityTest {

    @Test
    void protectedNoArgConstructorLeavesFieldsEmpty() {
        UserEntity entity = new UserEntity();

        assertThat(entity.getId()).isNull();
        assertThat(entity.getName()).isNull();
        assertThat(entity.getAge()).isNull();
        assertThat(entity.getEmail()).isNull();
    }
}
