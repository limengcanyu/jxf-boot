package org.asura.redis.reactive.domain;

/**
 * 用户资料，作为 JSON 整体缓存。
 *
 * <p>和 {@link UserSession} 的区别是：资料是"读多写少、整体使用"的，用 Value 存一个 JSON 就够了，
 * 没必要拆成 Hash。选结构看访问模式，不看数据长什么样。</p>
 */
public record UserProfile(String userId, String username, String email, String department) {

    public UserProfile {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("用户编号不能为空");
        }
        if (username == null || username.isBlank()) {
            throw new IllegalArgumentException("用户名不能为空");
        }
    }
}
