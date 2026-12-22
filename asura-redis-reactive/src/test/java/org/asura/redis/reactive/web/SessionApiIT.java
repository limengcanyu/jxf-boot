package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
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
import org.springframework.data.redis.connection.ReactiveRedisConnection;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

    @Autowired
    private ReactiveRedisConnectionFactory connectionFactory;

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

        // 接口回的是 JSON 数组（Mono<List<String>>），客户端要按 List 解，别用 bodyToFlux(String)——
        // 后者会把整个数组当成一个字符串元素，断言里就会出现 "["u1"]" 这种套了两层的结果
        List<String> online = client.get().uri("/api/sessions")
                .retrieve()
                .bodyToMono(new org.springframework.core.ParameterizedTypeReference<List<String>>() {
                })
                .block(TIMEOUT);

        assertThat(online).contains(userId);
        assertThat(online).allSatisfy(id -> assertThat(id).doesNotContain(":session:"));
    }

    @Test
    void statsReportsRankingTtlAsNeverExpires() {
        login(newId(), "zhangsan", "10.0.0.1");

        StatsResponse stats = client.get().uri("/api/stats")
                .retrieve().bodyToMono(StatsResponse.class).block(TIMEOUT);

        assertThat(stats.sessionCount()).isPositive();
        assertThat(stats.ttlSeconds()).isEqualTo(-1L);
    }

    @Test
    void statsLiveOutsideCollectionPathSoUserIdStatsStaysReadable() {
        // 固定段 /stats 原来和 /{userId} 抢同一个 URL，Spring 优先常量段：
        // userId 叫 stats 的用户能登录成功，但 GET 永远返回统计数据（200，body 是别人的）
        String userId = "stats";

        login(userId, "zhangsan", "10.0.0.1");
        SessionResponse found = client.get().uri("/api/sessions/{id}", userId)
                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT);

        assertThat(found.userId()).isEqualTo("stats");
        assertThat(found.username()).isEqualTo("zhangsan");

        StatsResponse stats = client.get().uri("/api/stats")
                .retrieve().bodyToMono(StatsResponse.class).block(TIMEOUT);
        assertThat(stats.sessionCount()).isPositive();
    }

    @Test
    void rawOfMissingSessionReturns404InsteadOfEmptyObject() {
        // 原来 200 + {}：同一个 userId 上 GET /api/sessions/{id} 是 404、/raw 是 200，
        // 探针按 /raw 判断会得出"会话存在但是空的"
        assertThat(statusOfGet("/api/sessions/nobody-" + newId() + "/raw")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void unreadableSessionHashIsTreatedAsMissingAndCounted() {
        String userId = newId();
        // 绕过序列化器直接写一个非 JSON 的值：redis-cli HSET、其它语言写的 key 都是这个形态。
        // 旧实现里这个 userId 会永久 500，重启也治不好
        rawHashSet(keys.session(userId), "username", "zs");

        long before = corruptReads();
        assertThat(statusOfGet("/api/sessions/" + userId)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOfGet("/api/sessions/" + userId + "/raw")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(corruptReads()).isEqualTo(before + 2);
    }

    @Test
    void nonNumericLoginAtIsTreatedAsMissingAndCounted() {
        String userId = newId();
        // 三个字段都是合法 JSON，只有 loginAt 是字符串形式的数字。
        // 旧实现 ((Number) loginAt) 抛 ClassCastException → 500「服务内部错误」，脏读计数一动不动；
        // 而同一个 key 的 /raw 仍然 200，两个接口对同一份数据给出互相矛盾的答案
        rawHashSet(keys.session(userId), "username", "\"zhangsan\"");
        rawHashSet(keys.session(userId), "ip", "\"10.0.0.1\"");
        rawHashSet(keys.session(userId), "loginAt", "\"1796816469114\"");

        long before = corruptReads();
        assertThat(statusOfGet("/api/sessions/" + userId)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(corruptReads()).isEqualTo(before + 1);
        // 同一个 key 至少要在 /raw 上看得见，才能确认"数据还在、只是读不出来"
        assertThat(statusOfGet("/api/sessions/" + userId + "/raw")).isEqualTo(HttpStatus.OK);
    }

    @Test
    void whitespaceUserIdCollapsesToOneSessionAndOneRankingEntry() {
        String userId = newId();

        // 同一个人两种写法：不归一就是两个 key、两个榜位，列表里还会同时出现两种写法
        login(" " + userId + " ", "zhangsan", "10.0.0.1");
        login(userId, "zhangsan", "10.0.0.1");

        List<String> online = client.get().uri("/api/sessions")
                .retrieve()
                .bodyToMono(new org.springframework.core.ParameterizedTypeReference<List<String>>() {
                })
                .block(TIMEOUT);
        assertThat(online).contains(userId).doesNotContain(" " + userId + " ");

        // 分数是累计登录次数：两次登录都归到同一个成员上，所以是 2 不是两条 1
        RankingEntryResponse entry = client.get().uri("/api/ranking/{id}", userId)
                .retrieve().bodyToMono(RankingEntryResponse.class).block(TIMEOUT);
        assertThat(entry.score()).isEqualTo(2.0);
        assertThat(entry.userId()).isEqualTo(userId);

        // 带空白去读也读得到同一个会话（入口归一）
        SessionResponse found = client.get().uri("/api/sessions/{id}", " " + userId + " ")
                .retrieve().bodyToMono(SessionResponse.class).block(TIMEOUT);
        assertThat(found.userId()).isEqualTo(userId);
    }

    @Test
    void rejectsZeroTopInsteadOfReturningFullPage() {
        login(newId(), "zhangsan", "10.0.0.1");

        // top=0 曾经按默认值返回 10 条：调用方要"一条都不要"，却拿到满满一页
        HttpStatus status = client.get().uri("/api/ranking?top=0")
                .exchangeToMono(response -> response.bodyToMono(String.class)
                        .map(body -> {
                            assertThat(body).contains("INVALID_ARGUMENT");
                            return HttpStatus.valueOf(response.statusCode().value());
                        }))
                .block(TIMEOUT);

        assertThat(status).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unreadableRankingMemberFailsLoudlyInsteadOfTruncatingTheArray() {
        String garbage = "ghost-" + newId();
        zAddRaw(garbage);
        try {
            // 关键：状态码必须是 5xx。直出 Flux 时第一个元素写出去 200 就定了，
            // 后面这个成员反序列化失败只能断开连接 —— 客户端收到"200 + 半截数组"，和成功无法区分
            HttpStatus status = client.get().uri("/api/ranking?top=100")
                    .exchangeToMono(response -> response.bodyToMono(String.class)
                            .map(body -> {
                                assertThat(body).contains("DATA_UNREADABLE");
                                return HttpStatus.valueOf(response.statusCode().value());
                            }))
                    .block(TIMEOUT);

            assertThat(status.is5xxServerError()).isTrue();
        } finally {
            zRemRaw(garbage);
        }
    }

    @Test
    void wrongTypeKeyFailsAsProblemDetailInsteadOfDefaultErrorBody() {
        // 会话该是 Hash，这里塞一个 String：Redis 会回 WRONGTYPE。
        // 改前这条路径没有任何 @ExceptionHandler 接住，落的是 WebFlux 默认错误体
        // {"timestamp","path","error":"Internal Server Error","trace":"…整条堆栈…"}——
        // 与"所有错误都是 problem+json 同一套信封"的说法正好相反，还把堆栈回给了调用方。
        String userId = "wrong-type-" + newId();
        ReactiveRedisConnection connection = connectionFactory.getReactiveConnection();
        connection.stringCommands().set(bytes(keys.session(userId)), bytes("not a hash")).block(TIMEOUT);
        try {
            ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/sessions/" + userId, null,
                    MediaType.APPLICATION_JSON, MediaType.APPLICATION_PROBLEM_JSON);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
            assertThat(response.getBody())
                    .contains("DATA_UNREADABLE")
                    .contains("数据无法解析")
                    .doesNotContain("timestamp")
                    .doesNotContain("trace")
                    .doesNotContain("io.lettuce")
                    .doesNotContain("Internal Server Error");
        } finally {
            connection.keyCommands().del(bytes(keys.session(userId))).block(TIMEOUT);
        }
    }

    @Test
    void rejectsIncompleteLoginPayload() {
        assertThat(statusOfPost("{\"username\":\"zhangsan\",\"ip\":\"10.0.0.1\"}"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void unknownPathReturnsProblemDetailInsteadOfDefaultBody() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/nope-" + newId(), null,
                MediaType.APPLICATION_JSON, MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("NOT_FOUND").contains("资源不存在");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void unsupportedMethodReturnsProblemDetailWithSupportedMethods() {
        ResponseEntity<String> response = exchange(HttpMethod.PUT, "/api/sessions/" + newId(), "{}",
                MediaType.APPLICATION_JSON, MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).contains("METHOD_NOT_ALLOWED").contains("DELETE, GET");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void unsupportedContentTypeReturnsProblemDetail() {
        ResponseEntity<String> response = exchange(HttpMethod.POST, "/api/sessions", "hi",
                MediaType.TEXT_PLAIN, MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(response.getBody()).contains("UNSUPPORTED_MEDIA_TYPE").contains("text/plain");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void unsatisfiableAcceptReturnsProblemDetail() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/sessions", null,
                MediaType.APPLICATION_JSON, MediaType.APPLICATION_XML);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getBody()).contains("NOT_ACCEPTABLE");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void nonNumericTopIsReportedAsInvalidParameter() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/ranking?top=abc", null,
                MediaType.APPLICATION_JSON, MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"parameter\":\"top\"").contains("abc");
        assertThat(response.getBody()).doesNotContain("For input string");
    }

    @Test
    void malformedJsonIsReportedAsInvalidBody() {
        ResponseEntity<String> response = exchange(HttpMethod.POST, "/api/sessions", "{bad",
                MediaType.APPLICATION_JSON, MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("INVALID_BODY");
        assertThat(response.getBody()).doesNotContain("timestamp");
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

    private long corruptReads() {
        return client.get().uri("/api/stats")
                .retrieve().bodyToMono(StatsResponse.class).block(TIMEOUT).corruptSessionReads();
    }

    /** 绕过序列化器写 Hash：模拟"别的客户端直接往 Redis 里塞裸字符串"。 */
    private void rawHashSet(String key, String field, String value) {
        ReactiveRedisConnection connection = connectionFactory.getReactiveConnection();
        connection.hashCommands().hSet(bytes(key), bytes(field), bytes(value)).block(TIMEOUT);
    }

    /** 同样绕过序列化器往 ZSet 塞一个成员，让反序列化在流中间炸。 */
    private void zAddRaw(String member) {
        ReactiveRedisConnection connection = connectionFactory.getReactiveConnection();
        connection.zSetCommands().zAdd(bytes(keys.ranking()), 1.0, bytes(member)).block(TIMEOUT);
    }

    private void zRemRaw(String member) {
        ReactiveRedisConnection connection = connectionFactory.getReactiveConnection();
        connection.zSetCommands().zRem(bytes(keys.ranking()), bytes(member)).block(TIMEOUT);
    }

    private static ByteBuffer bytes(String value) {
        return ByteBuffer.wrap(value.getBytes(StandardCharsets.UTF_8));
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

    /** 发一个原始请求，拿状态码 + 原始 body（错误信封要断言形状，不能反序列化成 DTO）。 */
    private ResponseEntity<String> exchange(HttpMethod method, String uri, String body,
            MediaType contentType, MediaType accept) {
        WebClient.RequestBodySpec spec = client.method(method).uri(uri).accept(accept);
        WebClient.RequestHeadersSpec<?> request = body == null ? spec : spec.contentType(contentType).bodyValue(body);
        return request.exchangeToMono(response -> response.toEntity(String.class)).block(TIMEOUT);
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
