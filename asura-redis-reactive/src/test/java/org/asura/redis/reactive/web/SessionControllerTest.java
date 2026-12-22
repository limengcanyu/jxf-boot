package org.asura.redis.reactive.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.LinkedHashMap;
import java.util.Map;
import org.asura.redis.reactive.domain.SessionStats;
import org.asura.redis.reactive.domain.UserSession;
import org.asura.redis.reactive.exception.SessionNotFoundException;
import org.asura.redis.reactive.service.SessionService;
import org.asura.redis.reactive.web.dto.LoginRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

/**
 * 会话接口的单测：只验证"参数怎么转给服务、结果怎么变成 DTO"。
 *
 * <p>WebFlux 的 controller 返回 `Mono`，不订阅就不会执行；所以这里统一用 StepVerifier 触发，
 * 顺带确认"服务报错时错误确实传到响应里"（而不是被包成一个 200 的空 body）。
 */
class SessionControllerTest {

    private SessionService sessions;

    private SessionController controller;

    @BeforeEach
    void setUp() {
        sessions = mock(SessionService.class);
        controller = new SessionController(sessions);
    }

    @Test
    @DisplayName("login 把请求体三个字段交给服务，并映射成响应")
    void loginMapsRequestAndResponse() {
        UserSession session = new UserSession("u1", "张三", "10.0.0.1", 1796816469114L);
        when(sessions.login("u1", "张三", "10.0.0.1")).thenReturn(Mono.just(session));

        StepVerifier.create(controller.login(new LoginRequest("u1", "张三", "10.0.0.1")))
                .assertNext(response -> {
                    assertThat(response.userId()).isEqualTo("u1");
                    assertThat(response.username()).isEqualTo("张三");
                    assertThat(response.ip()).isEqualTo("10.0.0.1");
                    assertThat(response.loginAtEpochMilli()).isEqualTo(1796816469114L);
                })
                .verifyComplete();
    }

    @Test
    @DisplayName("find 把服务的结果映射成响应")
    void findMapsResponse() {
        UserSession session = new UserSession("u1", "张三", "10.0.0.1", 1000L);
        when(sessions.find("u1")).thenReturn(Mono.just(session));

        StepVerifier.create(controller.find("u1"))
                .assertNext(response -> assertThat(response.username()).isEqualTo("张三"))
                .verifyComplete();
    }

    @Test
    @DisplayName("find 查不到时错误继续向上冒（由 exceptionHandler 变成 404）")
    void findPropagatesNotFound() {
        when(sessions.find("u404")).thenReturn(Mono.error(new SessionNotFoundException("u404")));

        StepVerifier.create(controller.find("u404"))
                .expectError(SessionNotFoundException.class)
                .verify();
    }

    @Test
    @DisplayName("logout 直接返回服务的 Mono<Void>")
    void logoutDelegates() {
        when(sessions.logout("u1")).thenReturn(Mono.empty());

        StepVerifier.create(controller.logout("u1")).verifyComplete();
        verify(sessions).logout("u1");
    }

    @Test
    @DisplayName("online 在出接口前收拢成 List：Flux 直出时错误发生在 200 之后，改不回状态码")
    void onlineCollectsIdsBeforeWritingResponse() {
        when(sessions.onlineUserIds()).thenReturn(Flux.just("u1", "u2"));

        StepVerifier.create(controller.online())
                .assertNext(ids -> assertThat(ids).containsExactly("u1", "u2"))
                .verifyComplete();
    }

    @Test
    @DisplayName("online 中途出错时错误在首字节前抛出（收拢的意义就在这儿）")
    void onlinePropagatesErrorBeforeWritingAnyElement() {
        when(sessions.onlineUserIds())
                .thenReturn(Flux.just("u1").concatWith(Flux.error(new IllegalStateException("boom"))));

        StepVerifier.create(controller.online())
                .expectError(IllegalStateException.class)
                .verify();
    }

    @Test
    @DisplayName("raw 原样透出 Hash 内容")
    void rawReturnsFields() {
        Map<Object, Object> fields = new LinkedHashMap<>();
        fields.put("username", "张三");
        when(sessions.rawHash("u1")).thenReturn(Mono.just(fields));

        StepVerifier.create(controller.raw("u1"))
                .assertNext(body -> assertThat(body).containsEntry("username", "张三"))
                .verifyComplete();
    }

    @Test
    @DisplayName("stats 映射成四个字段的响应，脏读计数一并透出")
    void statsMapsToResponse() {
        when(sessions.stats()).thenReturn(Mono.just(new SessionStats(2L, 3L, -1L, 7L)));

        StepVerifier.create(controller.stats())
                .assertNext(response -> {
                    assertThat(response.sessionCount()).isEqualTo(2L);
                    assertThat(response.rankingSize()).isEqualTo(3L);
                    assertThat(response.ttlSeconds()).isEqualTo(-1L);
                    assertThat(response.corruptSessionReads()).isEqualTo(7L);
                })
                .verifyComplete();
    }
}