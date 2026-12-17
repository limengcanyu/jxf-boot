package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.asura.redis.reactive.SessionKeys;
import org.asura.redis.reactive.web.dto.ProfileResponse;
import org.asura.redis.reactive.web.dto.RankingEntryResponse;
import org.asura.redis.reactive.web.dto.SessionResponse;
import org.asura.redis.reactive.web.dto.StatsResponse;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * 真起 Netty + 真连 Redis 容器，全部走 HTTP，不做 mock。
 *
 * <p>每个用例用带随机后缀的 userId，避免共享同一个 Redis 实例时相互污染；
 * 计数类断言一律用差值。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionApiIT extends AbstractRedisIntegrationTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    @LocalServerPort
    private int port;

    @Autowired
    private ReactiveRedisTemplate<String, Object> template;

    @Autowired
    private SessionKeys keys;

    private WebClient client;

    @BeforeEach
    void setUp() {
        client = WebClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void logsInThenReadsBackSameSession() {
        String userId = newId();

        SessionResponse created = login(userId, "zhangsan", "10.0.0.1");
        SessionResponse found = client.get().uri("/api/sessions/{id}", userId)
                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT);

        assertThat(created.userId()).isEqualTo(userId);
        assertThat(found.username()).isEqualTo("zhangsan");
        assertThat(found.ip()).isEqualTo("10.0.0.1");
        assertThat(found.loginAtEpochMilli()).isEqualTo(created.loginAtEpochMilli());
    }

    @Test
    void storesSessionAsThreeHashFields() {
        String userId = newId();
        login(userId, "zhangsan", "10.0.0.1");

        Map<Object, Object> raw = client.get().uri("/api/sessions/{id}/raw", userId)
                .retrieve().bodyToMono(new org.springframework.core.ParameterizedTypeReference<Map<Object, Object>>() {
                }).block(TIMEOUT);

        assertThat(raw).hasSize(3)
                .containsKeys("username", "ip", "loginAt");
        // JSON 序列化后字符串字段带引号，数字不带——用 redis-cli 看也是这个形态
        assertThat(String.valueOf(raw.get("username"))).isEqualTo("zhangsan");
    }

    @Test
    void reloginOverwritesSessionInsteadOfAppending() {
        String userId = newId();

        SessionResponse first = login(userId, "zhangsan", "10.0.0.1");
        SessionResponse second = login(userId, "zhangsan-renamed", "10.0.0.2");

        SessionResponse found = client.get().uri("/api/sessions/{id}", userId)
                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT);

        assertThat(second.loginAtEpochMilli()).isGreaterThanOrEqualTo(first.loginAtEpochMilli());
        assertThat(found.username()).isEqualTo("zhangsan-renamed");
        assertThat(found.ip()).isEqualTo("10.0.0.2");
    }

    @Test
    void logoutRemovesSessionAndRankingEntry() {
        String userId = newId();
        login(userId, "zhangsan", "10.0.0.1");

        client.delete().uri("/api/sessions/{id}", userId)
                .retrieve().toBodilessEntity().block(TIMEOUT);

        assertThat(statusOfGet("/api/sessions/" + userId)).isEqualTo(HttpStatus.NOT_FOUND);
        // 关键：分数减到 0 后条目要从 ZSet 摘掉，不能留"分数为 0 的僵尸"
        assertThat(template.opsForZSet().score(keys.ranking(), userId).block(TIMEOUT)).isNull();
    }

    @Test
    void secondLogoutReturns404() {
        String userId = newId();
        login(userId, "zhangsan", "10.0.0.1");
        client.delete().uri("/api/sessions/{id}", userId).retrieve().toBodilessEntity().block(TIMEOUT);

        assertThat(statusOfDelete("/api/sessions/" + userId)).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void rankingOrdersByLoginCountDescending() {
        String frequent = newId();
        String rare = newId();
        login(frequent, "a", "10.0.0.1");
        login(frequent, "a", "10.0.0.1");
        login(rare, "b", "10.0.0.2");

        List<RankingEntryResponse> ranking = client.get().uri("/api/ranking?top=100")
                .retrieve().bodyToFlux(RankingEntryResponse.class).collectList().block(TIMEOUT);

        int frequentIndex = indexOf(ranking, frequent);
        int rareIndex = indexOf(ranking, rare);
        assertThat(frequentIndex).isNotNegative();
        assertThat(rareIndex).isNotNegative();
        assertThat(frequentIndex).isLessThan(rareIndex);
        assertThat(ranking.get(frequentIndex).score()).isGreaterThan(ranking.get(rareIndex).score());
    }

    @Test
    void cachesProfileAfterFirstReadAndEvictsOnDemand() {
        String userId = newId();

        ProfileResponse profile = client.get().uri("/api/users/{id}", userId)
                .retrieve().bodyToMono(ProfileResponse.class).block(TIMEOUT);
        assertThat(profile.username()).isEqualTo("user-" + userId);
        // 第一次读必须把结果写回缓存，否则 Cache-Aside 就是只读缓存
        assertThat(template.hasKey(keys.profile(userId)).block(TIMEOUT)).isTrue();

        client.delete().uri("/api/users/{id}/cache", userId)
                .retrieve().toBodilessEntity().block(TIMEOUT);
        assertThat(template.hasKey(keys.profile(userId)).block(TIMEOUT)).isFalse();
    }

    @Test
    void onlineListExposesUserIdsWithoutKeyPrefix() {
        String userId = newId();
        login(userId, "zhangsan", "10.0.0.1");

        List<String> online = client.get().uri("/api/sessions")
                .retrieve().bodyToFlux(String.class).collectList().block(TIMEOUT);

        assertThat(online).contains(userId);
        assertThat(online).allSatisfy(id -> assertThat(id).doesNotContain(":session:"));
    }

    @Test
    void statsReportsRankingTtlAsNeverExpires() {
        login(newId(), "zhangsan", "10.0.0.1");

        StatsResponse stats = client.get().uri("/api/sessions/stats")
                .retrieve().bodyToMono(StatsResponse.class).block(TIMEOUT);

        assertThat(stats.sessionCount()).isPositive();
        assertThat(stats.ttlSeconds()).isEqualTo(-1L);
    }

    @Test
    void rejectsIncompleteLoginPayload() {
        assertThat(statusOfPost("{\"username\":\"zhangsan\",\"ip\":\"10.0.0.1\"}"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownSessionReturns404WithCode() {
        WebClientResponseException.NotFound error = (WebClientResponseException.NotFound) org.assertj.core.api.Assertions
                .catchThrowableOfType(
                        () -> client.get().uri("/api/sessions/{id}", "nobody-" + newId())
                                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT),
                        WebClientResponseException.NotFound.class);

        assertThat(error.getResponseBodyAsString()).contains("SESSION_NOT_FOUND");
    }

    @Test
    void logoutAfterRepeatedLoginStillLeavesRanking() {
        String userId = newId();
        // 登录两次 = 2 分。旧实现登出只减 1 分，减不到 0 就不摘成员，人已经登出却还在榜上
        login(userId, "zhangsan", "10.0.0.1");
        login(userId, "zhangsan", "10.0.0.1");
        assertThat(template.opsForZSet().score(keys.ranking(), userId).block(TIMEOUT)).isEqualTo(2.0);

        client.delete().uri("/api/sessions/{id}", userId).retrieve().toBodilessEntity().block(TIMEOUT);

        assertThat(template.opsForZSet().score(keys.ranking(), userId).block(TIMEOUT)).isNull();
        List<RankingEntryResponse> ranking = client.get().uri("/api/ranking?top=100")
                .retrieve().bodyToFlux(RankingEntryResponse.class).collectList().block(TIMEOUT);
        assertThat(indexOf(ranking, userId)).isNegative();
    }

    @Test
    void scoreEndpointReportsRealRank() {
        String top = newId();
        for (int i = 0; i < 3; i++) {
            login(top, "a", "10.0.0.1");
        }
        String second = newId();
        login(second, "b", "10.0.0.2");

        RankingEntryResponse entry = client.get().uri("/api/ranking/{id}", second)
                .retrieve().bodyToMono(RankingEntryResponse.class).block(TIMEOUT);

        // 名次不再是恒 0：第二名就是 2（ZREVRANK 的 0-based 值 +1）
        assertThat(entry.score()).isEqualTo(1.0);
        assertThat(entry.rank()).isPositive();
        assertThat(entry.rank()).isEqualTo(rankOf(second));
    }

    @Test
    void dirtyProfileCacheHealsInsteadOfFailing() {
        String userId = newId();
        // 直接往缓存 key 里塞一个非 UserProfile 的值，模拟旧版本/别人写进去的脏数据
        template.opsForValue().set(keys.profile(userId), "旧格式的脏数据").block(TIMEOUT);

        ProfileResponse profile = client.get().uri("/api/users/{id}", userId)
                .retrieve().bodyToMono(ProfileResponse.class).block(TIMEOUT);

        // 旧实现 cast 会抛 ClassCastException → 500，且脏数据不过期就一直 500
        assertThat(profile.username()).isEqualTo("user-" + userId);
        assertThat(template.opsForValue().get(keys.profile(userId)).block(TIMEOUT))
                .isInstanceOf(org.asura.redis.reactive.domain.UserProfile.class);
    }

    private long rankOf(String userId) {
        Long reverseRank = template.opsForZSet().reverseRank(keys.ranking(), userId).block(TIMEOUT);
        assertThat(reverseRank).isNotNull();
        return reverseRank + 1;
    }

    private SessionResponse login(String userId, String username, String ip) {
        return client.post().uri("/api/sessions")
                .bodyValue(new LoginRequestBody(userId, username, ip))
                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT);
    }

    private HttpStatus statusOfGet(String uri) {
        return client.get().uri(uri).exchangeToMono(response -> reactor.core.publisher.Mono
                .just(HttpStatus.valueOf(response.statusCode().value()))).block(TIMEOUT);
    }

    private HttpStatus statusOfDelete(String uri) {
        return client.delete().uri(uri).exchangeToMono(response -> reactor.core.publisher.Mono
                .just(HttpStatus.valueOf(response.statusCode().value()))).block(TIMEOUT);
    }

    private HttpStatus statusOfPost(String json) {
        return client.post().uri("/api/sessions")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .bodyValue(json)
                .exchangeToMono(response -> reactor.core.publisher.Mono
                        .just(HttpStatus.valueOf(response.statusCode().value())))
                .block(TIMEOUT);
    }

    private static int indexOf(List<RankingEntryResponse> ranking, String userId) {
        for (int i = 0; i < ranking.size(); i++) {
            if (ranking.get(i).userId().equals(userId)) {
                return i;
            }
        }
        return -1;
    }

    private static String newId() {
        return "u-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /** 测试里用独立 record 发请求，避免把 web dto 的校验逻辑带进来。 */
    private record LoginRequestBody(String userId, String username, String ip) {
    }
}
