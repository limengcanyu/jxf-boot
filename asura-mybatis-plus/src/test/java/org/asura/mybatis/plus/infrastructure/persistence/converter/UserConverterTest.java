package org.asura.mybatis.plus.infrastructure.persistence.converter;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 领域对象 ↔ 表实体的翻译。
 * <p>
 * 转换器是唯一该知道"字段怎么落库"的地方，所以"新建实体必须带 version=0 / deleted=0"
 * 这类默认值只能在这里测：漏了的话插入的第一行就是 version=null，之后乐观锁永远不生效。
 */
class UserConverterTest {

    @Test
    void toDomainMapsEveryColumn() {
        UserEntity entity = new UserEntity();
        entity.setId(3L);
        entity.setUsername("alice");
        entity.setAge(28);
        entity.setEmail("alice@example.com");
        entity.setStatus("DISABLED");
        entity.setVersion(4L);
        entity.setCreatedAt(LocalDateTime.of(2024, 5, 1, 10, 0));
        entity.setUpdatedAt(LocalDateTime.of(2024, 5, 2, 10, 0));

        User user = UserConverter.toDomain(entity);

        assertThat(user.id()).isEqualTo(3L);
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.age()).isEqualTo(28);
        assertThat(user.email()).isEqualTo("alice@example.com");
        assertThat(user.status()).isEqualTo(UserStatus.DISABLED);
        assertThat(user.version()).isEqualTo(4L);
        assertThat(user.createdAt()).isEqualTo(LocalDateTime.of(2024, 5, 1, 10, 0));
        assertThat(user.updatedAt()).isEqualTo(LocalDateTime.of(2024, 5, 2, 10, 0));
    }

    @Test
    void toNewEntityStartsAtVersionZeroAndNotDeleted() {
        User user = User.register("alice", 28, "alice@example.com");

        UserEntity entity = UserConverter.toNewEntity(user);

        assertThat(entity.getUsername()).isEqualTo("alice");
        assertThat(entity.getAge()).isEqualTo(28);
        assertThat(entity.getEmail()).isEqualTo("alice@example.com");
        assertThat(entity.getStatus()).isEqualTo("ACTIVE");
        assertThat(entity.getVersion()).isZero();
        assertThat(entity.getDeleted()).isZero();
        assertThat(entity.getId()).isNull();
    }

    @Test
    void copyOverwritesMutableColumnsOnly() {
        User user = User.register("alice", 29, "alice2@example.com");
        UserEntity entity = new UserEntity();
        entity.setId(9L);
        entity.setVersion(6L);
        entity.setDeleted(0);

        UserConverter.copy(user, entity);

        assertThat(entity.getAge()).isEqualTo(29);
        assertThat(entity.getEmail()).isEqualTo("alice2@example.com");
        assertThat(entity.getId()).isEqualTo(9L);
        assertThat(entity.getVersion()).isEqualTo(6L);
        assertThat(entity.getDeleted()).isZero();
    }

    @Test
    void unknownStatusInDatabaseFailsWithRowIdentity() {
        UserEntity entity = new UserEntity();
        entity.setId(42L);
        entity.setUsername("alice");
        entity.setAge(28);
        entity.setStatus("FROZEN");

        assertThatThrownBy(() -> UserConverter.toDomain(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("FROZEN")
                .hasMessageContaining("42");
    }

    @Test
    void missingStatusInDatabaseFailsWithRowIdentity() {
        UserEntity entity = new UserEntity();
        entity.setId(43L);
        entity.setUsername("bob");
        entity.setAge(30);

        // status 列为空时 valueOf(null) 抛的是 NPE，不接住就会变成一句没有上下文的 NullPointerException
        assertThatThrownBy(() -> UserConverter.toDomain(entity))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("43");
    }
}
