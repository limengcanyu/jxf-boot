package org.asura.security.security;

import org.springframework.stereotype.Component;

/**
 * "这条记录是不是当前登录人自己的"——全模块唯一的口径。
 *
 * <p>为什么需要它：{@code users.username} 在 MySQL 里是大小写不敏感的
 * （默认排序规则 {@code utf8mb4_0900_ai_ci}），{@code WHERE username = ?} 用 {@code ALICE}
 * 也能查到 {@code alice} 这条记录；但 Java 的 {@code String.equals} 区分大小写。
 * 两处直接写 {@code equals} 的后果实测过：
 * <ul>
 *   <li>{@code GET /api/users/Alice} 拿 alice 自己的令牌 → 403，看自己的资料被拒；</li>
 *   <li>{@code PUT /api/admin/users/ADMIN/enabled} → 200，管理员把自己禁掉，
 *       而这条路径本该被自锁保护挡成 409——最后一个 ADMIN 被禁，系统锁死。</li>
 * </ul>
 * 换成忽略大小写之后，两个入口都走同一段比较，不会再一处改了一处忘。
 *
 * <p>反过来在大小写敏感的库上（PostgreSQL，或 MySQL 用 {@code _bin} 排序规则），
 * 忽略大小写只会"多放一个查不到的路径进去"，不影响安全性。
 */
@Component("accountAccess")
public class AccountAccess {

    /** 用户名是否指向同一个账号（忽略大小写）。null 一律不相等，避免把匿名请求当成自己。 */
    public boolean isSelf(String username, String authenticatedName) {
        return username != null && authenticatedName != null && username.equalsIgnoreCase(authenticatedName);
    }
}
