package org.asura.mybatis.plus.infrastructure.persistence.converter;

import org.asura.mybatis.plus.domain.User;
import org.asura.mybatis.plus.domain.UserStatus;
import org.asura.mybatis.plus.infrastructure.persistence.entity.UserEntity;

public final class UserConverter {

    private UserConverter() {
    }

    public static User toDomain(UserEntity entity) {
        return User.reconstruct(entity.getId(), entity.getUsername(), entity.getAge(), entity.getEmail(),
                statusOf(entity), entity.getVersion(), entity.getCreatedAt(), entity.getUpdatedAt());
    }

    /**
     * 库里出现枚举里没有的状态（手工改库、回滚不彻底的迁移）时，裸的
     * {@code IllegalArgumentException: No enum constant} 既看不出是哪一行、也看不出取到了什么，
     * 只能靠猜；这里换成带主键与原始取值的异常。
     */
    private static UserStatus statusOf(UserEntity entity) {
        try {
            return UserStatus.valueOf(entity.getStatus());
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new IllegalStateException(
                    "t_user.status 出现未知取值：" + entity.getStatus() + "，id=" + entity.getId(), e);
        }
    }

    public static UserEntity toNewEntity(User user) {
        UserEntity entity = new UserEntity();
        copy(user, entity);
        entity.setVersion(0L);
        entity.setDeleted(0);
        return entity;
    }

    public static void copy(User user, UserEntity entity) {
        entity.setUsername(user.username());
        entity.setAge(user.age());
        entity.setEmail(user.email());
        entity.setStatus(user.status().name());
    }
}
