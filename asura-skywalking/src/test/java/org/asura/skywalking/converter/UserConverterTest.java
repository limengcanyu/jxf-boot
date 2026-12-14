package org.asura.skywalking.converter;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.asura.skywalking.dto.response.UserResponse;
import org.asura.skywalking.entity.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 实体 → 响应。
 *
 * <p>两个点：null 入参要返回 null（否则 {@code find()} 在"查到了但没数据"的场景会 NPE），
 * 以及六个字段必须一一对应——漏映射一个字段的症状是响应里少一个键，前端静默拿到 undefined。
 */
class UserConverterTest {

    @Test
    @DisplayName("null 入参返回 null，不抛异常")
    void nullEntityMapsToNull() {
        assertThat(UserConverter.toResponse(null)).isNull();
    }

    @Test
    @DisplayName("六个字段一一对应")
    void mapsAllFields() {
        LocalDateTime created = LocalDateTime.of(2026, 12, 14, 10, 30, 0);
        LocalDateTime updated = created.plusMinutes(5);
        User user = User.builder()
                .id(9L)
                .username("asura")
                .email("a@example.com")
                .phone("13800138000")
                .createdAt(created)
                .updatedAt(updated)
                .build();

        UserResponse response = UserConverter.toResponse(user);

        assertThat(response.id()).isEqualTo(9L);
        assertThat(response.username()).isEqualTo("asura");
        assertThat(response.email()).isEqualTo("a@example.com");
        assertThat(response.phone()).isEqualTo("13800138000");
        assertThat(response.createdAt()).isEqualTo(created);
        assertThat(response.updatedAt()).isEqualTo(updated);
    }

    @Test
    @DisplayName("空实体映射出全 null 字段，不抛异常")
    void emptyEntityMapsToEmptyResponse() {
        UserResponse response = UserConverter.toResponse(new User());

        assertThat(response.id()).isNull();
        assertThat(response.username()).isNull();
        assertThat(response.createdAt()).isNull();
    }
}