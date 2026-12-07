package org.asura.redis.support;

/**
 * Redis key 命名规则，集中一处，避免各业务随手拼字符串导致 key 不可治理。
 *
 * <p>统一结构：{@code {prefix}:{namespace}:{id}[:{suffix}]}，
 * 其中 {@code prefix} 由 {@code asura.redis.key-prefix} 决定。</p>
 */
public final class RedisKeys {

    private final String prefix;

    public RedisKeys(String prefix) {
        this.prefix = normalize(prefix);
    }

    private static String normalize(String prefix) {
        String raw = prefix == null ? "" : prefix.trim();
        while (raw.startsWith(":")) {
            raw = raw.substring(1);
        }
        while (raw.endsWith(":")) {
            raw = raw.substring(0, raw.length() - 1);
        }
        if (raw.isBlank()) {
            throw new IllegalStateException("Redis key 前缀不能为空");
        }
        if (raw.contains(" ")) {
            throw new IllegalStateException("Redis key 前缀不能包含空格: " + raw);
        }
        return raw;
    }

    public String prefix() {
        return prefix;
    }

    /** 业务值 key。 */
    public String value(String namespace, String id) {
        return join(prefix, namespace, id);
    }

    /** 空值标记 key：与业务值 key 同前缀，便于一起观察和清理。 */
    public String nullMarker(String namespace, String id) {
        return join(prefix, namespace, id, "null");
    }

    /** 缓存重建互斥锁 key。 */
    public String rebuildLock(String namespace, String id) {
        return join(prefix, namespace, id, "rebuild-lock");
    }

    /** 计数 / 限流 key。 */
    public String counter(String namespace, String id, String window) {
        return join(prefix, namespace, id, window);
    }

    /** 排行榜 key。 */
    public String leaderboard(String board) {
        return join(prefix, "rank", board);
    }

    /** 幂等 key。 */
    public String idempotency(String businessKey) {
        return join(prefix, "idem", businessKey);
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isBlank()) {
                throw new IllegalArgumentException("key 片段不能为空: " + java.util.Arrays.toString(parts));
            }
            if (sb.length() > 0) {
                sb.append(':');
            }
            sb.append(part.trim());
        }
        return sb.toString();
    }
}