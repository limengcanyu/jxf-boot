package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.redis.reactive.domain.RankingEntry;
import org.springframework.data.redis.serializer.SerializationException;
import org.asura.redis.reactive.domain.UserProfile;
import org.asura.redis.reactive.service.ProfileService;
import org.asura.redis.reactive.service.RankingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 排行榜与资料接口的单测。
 *
 * <p>两个值得钉住的点：`top` 的默认值 10 是<b>注解里</b>给的（`@RequestParam(defaultValue = "10")`），
 * 服务层还有一层 `ranking-size` 封顶；这两个数字不同，别指望一个管另一个。
 */
class RankingControllerTest {

    private RankingService ranking;

    private ProfileService profiles;

    private RankingController controller;

    @BeforeEach
    void setUp() {
        ranking = mock(RankingService.class);
        profiles = mock(ProfileService.class);
        controller = new RankingController(ranking, profiles);
    }

    @Test
    @DisplayName("ranking 把 top 参数透传，并映射名次与分数")
    void rankingMapsEntries() {
        when(ranking.top(5)).thenReturn(Flux.just(new RankingEntry(1L, "u1", 3.0)));

        StepVerifier.create(controller.ranking(5))
                .assertNext(entries -> {
                    assertThat(entries).hasSize(1);
                    assertThat(entries.get(0).rank()).isEqualTo(1L);
                    assertThat(entries.get(0).userId()).isEqualTo("u1");
                    assertThat(entries.get(0).score()).isEqualTo(3.0);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("没传 top 时把 null 交给服务层：分散在两个地方给默认值迟早对不上")
    void rankingPassesNullTopThrough() {
        when(ranking.top(null)).thenReturn(Flux.empty());

        StepVerifier.create(controller.ranking(null))
                .assertNext(entries -> assertThat(entries).isEmpty())
                .verifyComplete();

        verify(ranking).top(null);
    }

    @Test
    @DisplayName("榜单里某个成员反序列化失败时，错误在写出第一个元素之前抛出")
    void rankingFailsBeforeFirstElementOnUnreadableMember() {
        when(ranking.top(10)).thenReturn(Flux.just(new RankingEntry(1L, "u1", 1.0))
                .concatWith(Flux.error(new SerializationException("Unrecognized token 'ghost'"))));

        StepVerifier.create(controller.ranking(10))
                .expectError(SerializationException.class)
                .verify();
    }

    @Test
    @DisplayName("scoreOf 查单个用户")
    void scoreOfMapsEntry() {
        when(ranking.of("u1")).thenReturn(Mono.just(new RankingEntry(0L, "u1", 7.5)));

        StepVerifier.create(controller.scoreOf("u1"))
                .assertNext(response -> assertThat(response.score()).isEqualTo(7.5))
                .verifyComplete();
    }

    @Test
    @DisplayName("profile 回源/命中都由服务决定，控制器只负责映射")
    void profileMapsFields() {
        when(profiles.find("u1")).thenReturn(Mono.just(new UserProfile("u1", "张三", "u1@asura.local", "平台组")));

        StepVerifier.create(controller.profile("u1"))
                .assertNext(response -> {
                    assertThat(response.userId()).isEqualTo("u1");
                    assertThat(response.email()).isEqualTo("u1@asura.local");
                    assertThat(response.department()).isEqualTo("平台组");
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("evict 返回 204 语义的 Mono<Void>，不把布尔删没删到透给调用方")
    void evictReturnsEmptyMono() {
        when(profiles.evict("u1")).thenReturn(Mono.just(true));

        StepVerifier.create(controller.evict("u1")).verifyComplete();
        verify(profiles).evict("u1");
    }
}