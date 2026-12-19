package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.converter;

import java.time.Instant;

import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.user.entity.UserEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserConverterTest {

    private final UserConverter converter = new UserConverter();

    @Test
    @DisplayName("order_count 为 null 时按 0 处理，不能把 NPE 带给领域层")
    void nullOrderCountBecomesZero() {
        UserEntity entity = new UserEntity();
        entity.setId(1L);
        entity.setUsername("alice");
        entity.setDisplayName("爱丽丝");
        entity.setOrderCount(null);
        entity.setCreatedAt(Instant.EPOCH);

        User user = converter.toDomain(entity);

        assertThat(user.orderCount()).isZero();
        assertThat(user.username()).isEqualTo("alice");
        assertThat(user.createdAt()).isEqualTo(Instant.EPOCH);
    }

    @Test
    @DisplayName("实体 getter/setter 可完整往返")
    void entityRoundTrip() {
        UserEntity entity = new UserEntity();
        entity.setId(2L);
        entity.setUsername("bob");
        entity.setDisplayName("鲍勃");
        entity.setOrderCount(5);
        entity.setCreatedAt(Instant.EPOCH);

        assertThat(entity.getId()).isEqualTo(2L);
        assertThat(entity.getUsername()).isEqualTo("bob");
        assertThat(entity.getDisplayName()).isEqualTo("鲍勃");
        assertThat(entity.getOrderCount()).isEqualTo(5);
        assertThat(converter.toDomain(entity).orderCount()).isEqualTo(5);
    }

}