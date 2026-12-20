package org.asura.redis.reactive.web.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.asura.redis.reactive.domain.RankingEntry;
import org.asura.redis.reactive.domain.SessionStats;
import org.asura.redis.reactive.domain.UserProfile;
import org.asura.redis.reactive.domain.UserSession;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * DTO 映射的单测。
 *
 * <p>四个 `of` 方法都是"逐字段抄一遍"，最容易出的事故是两个 `String` 字段顺序抄反
 * （`username`/`email`、`itemCode`/`itemName` 这种），编译器完全看不出来，
 * 所以用整体 `isEqualTo` 构造期望值来断言字段位置。
 */
class DtoMappingTest {

    @Test
    @DisplayName("会话响应逐字段对应")
    void sessionResponseMatchesDomain() {
        assertThat(SessionResponse.of(new UserSession("u1", "张三", "10.0.0.1", 1000L)))
                .isEqualTo(new SessionResponse("u1", "张三", "10.0.0.1", 1000L));
    }

    @Test
    @DisplayName("资料响应逐字段对应")
    void profileResponseMatchesDomain() {
        assertThat(ProfileResponse.of(new UserProfile("u1", "张三", "u1@asura.local", "平台组")))
                .isEqualTo(new ProfileResponse("u1", "张三", "u1@asura.local", "平台组"));
    }

    @Test
    @DisplayName("排行榜条目响应保留名次")
    void rankingEntryResponseKeepsRank() {
        assertThat(RankingEntryResponse.of(new RankingEntry(3L, "u3", 1.5)))
                .isEqualTo(new RankingEntryResponse(3L, "u3", 1.5));
    }

    @Test
    @DisplayName("统计数据响应保留 -1 / -2 这两个特殊 TTL 值")
    void statsResponseKeepsSpecialTtl() {
        assertThat(StatsResponse.of(new SessionStats(2L, 3L, -1L, 0L)))
                .isEqualTo(new StatsResponse(2L, 3L, -1L, 0L));
        assertThat(StatsResponse.of(new SessionStats(0L, 0L, -2L, 5L)))
                .isEqualTo(new StatsResponse(0L, 0L, -2L, 5L));
    }

    @Test
    @DisplayName("UserProfile 缺 userId / username 直接拒绝")
    void profileRejectsBlankFields() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfile(" ", "张三", "a@b.c", "平台组"))
                .withMessageContaining("用户编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfile("u1", " ", "a@b.c", "平台组"))
                .withMessageContaining("用户名不能为空");
        // null 走 `== null` 那一侧，空白走 isBlank()，两边都要有
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfile(null, "张三", "a@b.c", "平台组"))
                .withMessageContaining("用户编号不能为空");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new UserProfile("u1", null, "a@b.c", "平台组"))
                .withMessageContaining("用户名不能为空");
    }
}