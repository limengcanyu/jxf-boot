package org.asura.redis.reactive.support;

import org.asura.redis.reactive.config.SessionProperties;
import org.springframework.stereotype.Component;

/**
 * key 的唯一构造点。
 *
 * <p>散落在各处拼 key 是 Redis 项目最常见的维护负担：改前缀要全仓搜字符串，漏一处就是线上脏数据。
 * 把拼接收进一个类，改前缀只改一行。</p>
 */
@Component
public class SessionKeys {

    private final String prefix;

    public SessionKeys(SessionProperties properties) {
        this.prefix = properties.normalizedPrefix();
    }

    /** 传空串等于"会话 key 的前缀"，用于剥前缀或做模式匹配。 */
    public String session(String userId) {
        return prefix + ":session:" + userId;
    }

    public String sessionPattern() {
        return prefix + ":session:*";
    }

    public String ranking() {
        return prefix + ":ranking";
    }

    public String profile(String userId) {
        return prefix + ":user:" + userId;
    }
}
