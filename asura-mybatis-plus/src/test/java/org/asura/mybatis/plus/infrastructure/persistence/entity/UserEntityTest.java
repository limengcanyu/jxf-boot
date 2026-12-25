package org.asura.mybatis.plus.infrastructure.persistence.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 实体是逻辑删除列的最终载体：{@code deleted=1} 必须能读回来，
 * 否则"已删除"的行在下游一律被当成 0（=未删除）。
 */
class UserEntityTest {

    @Test
    void deletedColumnRoundTrips() {
        UserEntity entity = new UserEntity();

        entity.setDeleted(1);

        assertThat(entity.getDeleted()).isEqualTo(1);
    }
}