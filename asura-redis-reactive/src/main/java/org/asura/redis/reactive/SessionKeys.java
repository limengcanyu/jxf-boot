package org.asura.redis.reactive;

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

    /**
     * 会话 key。
     *
     * <p>{@code userId} 在这里统一 trim：{@code "u1"} 与 {@code " u1 "} 必须是同一个会话。
     * 不归一的话，同一个人在 Redis 里占两个 key、在排行榜上占两个名次，而且列表里会同时出现
     * 两种写法，运维根本分不清是两个人还是一个人。传空串时得到的是会话 key 的前缀，
     * {@code onlineUserIds()} 靠它剥前缀。</p>
     */
    public String session(String userId) {
        return prefix + ":session:" + userId.trim();
    }

    public String sessionPattern() {
        return prefix + ":session:*";
    }

    public String ranking() {
        return prefix + ":ranking";
    }

    public String profile(String userId) {
        return prefix + ":user:" + userId.trim();
    }
}
