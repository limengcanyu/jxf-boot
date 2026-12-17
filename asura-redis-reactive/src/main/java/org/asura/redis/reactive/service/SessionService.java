package org.asura.redis.reactive.service;

import java.time.Duration;
import java.util.Map;
import org.asura.redis.reactive.config.SessionProperties;
import org.asura.redis.reactive.domain.SessionStats;
import org.asura.redis.reactive.domain.UserSession;
import org.asura.redis.reactive.SessionKeys;
import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 会话的读写，全部基于 Hash。
 *
 * <p>和命令式 {@code RedisTemplate} 最大的区别不是"方法返回 Mono"，而是<b>每一步都要显式串起来</b>：
 * 命令式里 {@code putAll} 返回 void，天然按语句顺序执行；响应式里 {@code putAll} 只是"描述一个未来会发生的操作"，
 * 不 subscribe 就什么都不会发生，而 {@code flatMap} 又会并发。所以"先写 Hash、再设过期、最后加分"这种有顺序依赖的
 * 写操作，必须用 {@code then} 串（本文用 {@code then}），不能用 {@code flatMap}。</p>
 */
@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);

    private final ReactiveRedisTemplate<String, Object> template;
    private final SessionKeys keys;
    private final SessionProperties properties;

    public SessionService(ReactiveRedisTemplate<String, Object> template, SessionKeys keys,
            SessionProperties properties) {
        this.template = template;
        this.keys = keys;
        this.properties = properties;
    }

    /** 登录：写 Hash → 设 TTL → 排行榜加分。三步有顺序依赖，用 then 串。 */
    public Mono<UserSession> login(String userId, String username, String ip) {
        UserSession session = new UserSession(userId, username, ip, System.currentTimeMillis());
        String sessionKey = keys.session(userId);

        return template.opsForHash().putAll(sessionKey, session.toHash())
                .then(template.expire(sessionKey, properties.sessionTtl()))
                // 分数就是"累计登录次数"，所以这里用累加（ZINCRBY）。别用 ZADD 覆盖成 1——
                // 那样排行榜上所有人的分数都相等，榜单退化成"按 userId 字典序"的在线名单
                .then(template.opsForZSet().incrementScore(keys.ranking(), userId, 1.0))
                .thenReturn(session);
    }

    /**
     * 读会话。
     *
     * <p>Spring Data Redis 4 把 {@code opsForHash().entries()} 的返回类型从 {@code Mono<Map>}
     * 改成了 {@code Flux<Map.Entry>}——一个 key 的多个字段现在是一条条流出来的。
     * 需要整体时用 {@code collectMap} 收拢；key 不存在时是空 {@code Flux}，
     * 所以这时 {@code switchIfEmpty} 才会正常触发。</p>
     */
    public Mono<UserSession> find(String userId) {
        return hashOf(userId)
                .filter(fields -> !fields.isEmpty())
                .map(fields -> UserSession.fromHash(userId, fields))
                .switchIfEmpty(Mono.error(new SessionNotFoundException(userId)));
    }

    /**
     * 登出：删 Hash → 把该用户从排行榜摘掉（ZREM），不靠"减 1 分"。
     *
     * <p>这里曾经是"分数 -1，减到 0 才 ZREM"。两个问题：</p>
     * <ol>
     *   <li>分数是累计登录次数。同一用户登录两次是 2 分，登出一次变 1 分，永远减不到 0——
     *       已经登出的人会一直挂在活跃榜上；</li>
     *   <li>登出与人是否在线本来就一一对应：会话删了就该离榜，不需要拿分数当开关。</li>
     * </ol>
     *
     * <p>{@code ZREM} 是幂等的，并发登出也不会把分数减成负数。</p>
     */
    public Mono<Void> logout(String userId) {
        String sessionKey = keys.session(userId);
        String rankingKey = keys.ranking();

        return template.delete(sessionKey)
                // 用 DEL 的返回值判存在：DEL 返回"真正删掉几个 key"，一次往返就把"判存在 + 删"做完。
                // 原来先 HLEN 再 DEL 是两次 RTT，并发登出时两边都看到 size>0，分数会被减两次。
                // defaultIfEmpty 兜住"命令没有返回值"这种异常情况：NULL 当不存在处理，
                // 不能让登出静默返回 204 —— 调用方以为登出了，会话其实还在
                .defaultIfEmpty(0L)
                .flatMap(deleted -> deleted > 0
                        ? template.opsForZSet().remove(rankingKey, userId).then()
                        : Mono.<Void>error(new SessionNotFoundException(userId)))
                .doOnSuccess(ignored -> log.debug("会话已删除: userId={}", userId))
                .then();
    }

    /**
     * 当前在线用户编号。
     *
     * <p>这里用 {@code KEYS} 只是为了演示"结果天然是 {@code Flux}"。生产环境<b>不要</b>用 KEYS：
     * Redis 单线程，扫描全库的 key 会阻塞所有其它请求；要用 {@code SCAN} 游标分批（{@code RedisTemplate}
     * 的 {@code scan()} 或 Lettuce 的 {@code scan} 命令）。</p>
     */
    public Flux<String> onlineUserIds() {
        // keys() 回来的是完整 key，对外只该暴露 userId，前缀在这里剥掉
        int prefixLength = keys.session("").length();
        return template.keys(keys.sessionPattern())
                .map(key -> key.substring(prefixLength))
                .sort();
    }

    /**
     * 三个指标一次拿。
     *
     * <p>{@code Mono.zip} 让三个往返同时发出，总耗时取决于最慢的那个，而不是三者之和。
     * 这是响应式最实用的优化：命令式里写三次 {@code redisTemplate.xxx()}，就是三次串行的 RTT。</p>
     */
    public Mono<SessionStats> stats() {
        String rankingKey = keys.ranking();

        Mono<Long> sessionCount = template.keys(keys.sessionPattern()).count();
        Mono<Long> rankingSize = template.opsForZSet().size(rankingKey).defaultIfEmpty(0L);
        // getExpire 返回 Duration（不是秒数）。实测：key 永不过期时 Spring 给 Duration.ZERO，
        // key 不存在时给空 Mono。这里翻译回 Redis 自己的 TTL 语义：-1 永不过期、-2 不存在
        Mono<Long> ttlSeconds = template.getExpire(rankingKey)
                .map(duration -> duration.isZero() ? -1L : duration.toSeconds())
                .defaultIfEmpty(-2L);

        return Mono.zip(sessionCount, rankingSize, ttlSeconds)
                .map(tuple -> new SessionStats(tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    /** 会话的原始 Hash，用于演示"只取单字段"不需要反序列化整个对象。 */
    public Mono<Map<Object, Object>> rawHash(String userId) {
        return hashOf(userId);
    }

    /** {@code entries()} 返回 Flux<Entry>，需要整体时在这里收拢，别在每个调用点各收一次。 */
    private Mono<Map<Object, Object>> hashOf(String userId) {
        return template.opsForHash().entries(keys.session(userId))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }
}
