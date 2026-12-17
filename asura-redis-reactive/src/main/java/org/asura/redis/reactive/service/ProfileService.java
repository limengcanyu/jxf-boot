package org.asura.redis.reactive.service;

import java.util.concurrent.locks.LockSupport;
import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.UserProfile;
import org.asura.redis.reactive.SessionKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * 用户资料缓存（Cache-Aside），基于 Value 结构。
 *
 * <p>两个容易写错的地方：</p>
 * <ol>
 *   <li>{@code switchIfEmpty} 里不能直接调用回源方法，要用 {@code Mono.defer} 包一层——否则回源代码在
 *       组装阶段就执行了，缓存命中也照样查库；</li>
 *   <li>回源如果只能走阻塞 API（JDBC、读文件），必须 {@code subscribeOn(boundedElastic())}，
 *       绝不能落在 Netty 的 event loop 上。</li>
 * </ol>
 */
@Service
public class ProfileService {

    private static final Logger log = LoggerFactory.getLogger(ProfileService.class);

    private final ReactiveRedisTemplate<String, Object> template;
    private final SessionKeys keys;
    private final SessionProperties properties;

    public ProfileService(ReactiveRedisTemplate<String, Object> template, SessionKeys keys,
            SessionProperties properties) {
        this.template = template;
        this.keys = keys;
        this.properties = properties;
    }

    public Mono<UserProfile> find(String userId) {
        String key = keys.profile(userId);

        return template.opsForValue().get(key)
                // 用 ofType 而不是 cast：缓存里如果是别的类型（旧版本写进去的 Map、被别人复用的 key），
                // cast 会抛 ClassCastException 变成 500，而且只要这条脏数据不过期就一直 500。
                // ofType 不匹配时当作未命中，回源后覆盖掉它，能自愈
                .ofType(UserProfile.class)
                .switchIfEmpty(Mono.defer(() -> loadSlowly(userId)
                        .flatMap(profile -> template.opsForValue()
                                .set(key, profile, properties.sessionTtl())
                                .thenReturn(profile))));
    }

    /** 模拟"只能同步调用"的回源端（真项目里是 JDBC）。 */
    private Mono<UserProfile> loadSlowly(String userId) {
        return Mono.fromCallable(() -> {
                    LockSupport.parkNanos(20_000_000L);
                    log.debug("回源加载用户资料: userId={}", userId);
                    return new UserProfile(userId, "user-" + userId,
                            userId + "@asura.local", "平台组");
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    /** 主动失效，写操作后必须调用，否则缓存里一直是旧资料。 */
    public Mono<Boolean> evict(String userId) {
        // delete 返回删除成功的 key 数（Mono<Long>），不是 Boolean
        return template.delete(keys.profile(userId)).map(count -> count > 0);
    }
}
