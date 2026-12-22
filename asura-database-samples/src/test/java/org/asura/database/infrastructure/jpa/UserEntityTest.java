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
        // 无参构造（Hibernate 从库里读回来时用）不是"新增"，拿它去 save 必须走 merge 而不是 persist
        assertThat(entity.isNew()).isFalse();
    }

    @Test
    void newFlagIsIndependentOfPrimaryKey() {
        // 主键由应用侧生成，永远非空 —— 所以"是不是新增"不能靠主键判断，必须由调用方显式告诉 Spring Data
        assertThat(new UserEntity(1L, "张三", 30, "a@example.com", true).isNew()).isTrue();
        assertThat(new UserEntity(1L, "张三", 30, "a@example.com", false).isNew()).isFalse();
    }
}
