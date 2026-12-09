package org.asura.redis.reactive.web;

import java.util.Map;
import org.asura.redis.reactive.service.SessionService;
import org.asura.redis.reactive.web.dto.LoginRequest;
import org.asura.redis.reactive.web.dto.SessionResponse;
import org.asura.redis.reactive.web.dto.StatsResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/sessions")
public class SessionController {

    private final SessionService sessions;

    public SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<SessionResponse> login(@RequestBody LoginRequest request) {
        return sessions.login(request.userId(), request.username(), request.ip())
                .map(SessionResponse::of);
    }

    @GetMapping("/{userId}")
    public Mono<SessionResponse> find(@PathVariable String userId) {
        return sessions.find(userId).map(SessionResponse::of);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> logout(@PathVariable String userId) {
        return sessions.logout(userId);
    }

    /** 在线用户编号。返回 Flux：结果集多大，就流式吐多少，不需要先攒成 List。 */
    @GetMapping
    public Flux<String> online() {
        return sessions.onlineUserIds();
    }

    /** 原始 Hash，用来看清 JSON 序列化之后每个字段真正存了什么。 */
    @GetMapping("/{userId}/raw")
    public Mono<Map<Object, Object>> raw(@PathVariable String userId) {
        return sessions.rawHash(userId);
    }

    @GetMapping("/stats")
    public Mono<StatsResponse> stats() {
        return sessions.stats().map(StatsResponse::of);
    }
}
