package org.asura.redis.reactive.web;

import java.util.List;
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
import reactor.core.publisher.Mono;

/**
 * 会话接口。
 *
 * <p>类上挂 {@code /api} 而不是 {@code /api/sessions}，是为了让 {@code /api/stats} 落在
 * 集合路径<b>之外</b>：只要类上还挂着 {@code /api/sessions}，同级的 {@code @GetMapping("/stats")}
 * 就会和 {@code @GetMapping("/{userId}")} 抢同一个 URL，而 Spring 一定优先常量段——
 * 结果是"userId 恰好叫 stats"的用户登录成功、却永远读不出来（201 之后 GET 返回的是统计数据）。
 * userId 是外部输入，任何固定单词都可能撞上，所以统计不能挂在集合路径下。</p>
 */
@RestController
@RequestMapping("/api")
public class SessionController {

    private final SessionService sessions;

    public SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping("/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<SessionResponse> login(@RequestBody LoginRequest request) {
        return sessions.login(request.userId(), request.username(), request.ip())
                .map(SessionResponse::of);
    }

    @GetMapping("/sessions/{userId}")
    public Mono<SessionResponse> find(@PathVariable String userId) {
        return sessions.find(userId).map(SessionResponse::of);
    }

    @DeleteMapping("/sessions/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> logout(@PathVariable String userId) {
        return sessions.logout(userId);
    }

    /**
     * 在线用户编号。
     *
     * <p>服务层是 {@code Flux}（结果集多大就流多少），但出接口前先 {@code collectList()}。
     * 原因不是"要排序"，而是<b>错误发生的位置</b>：直接回 {@code Flux} 时，Spring 写出第一个元素
     * 就把 200 和响应头发出去了，之后 Redis 连接抖动或某个 key 反序列化失败，
     * 状态码已经改不回来——客户端拿到的是"200 + 半截 JSON 数组"，和成功无法区分。
     * 收拢之后任何错误都在首字节之前发生，能老老实实变成 500。</p>
     *
     * <p>这里的条数由在线会话数决定，和 {@code KEYS} 的扫描量一致，没有"流式省内存"的好处；
     * 真要拉百万级 key 必须换成 {@code SCAN}（见 README 第 8 节）。</p>
     */
    @GetMapping("/sessions")
    public Mono<List<String>> online() {
        return sessions.onlineUserIds().collectList();
    }

    /** 原始 Hash，用来看清 JSON 序列化之后每个字段真正存了什么。会话不存在时 404。 */
    @GetMapping("/sessions/{userId}/raw")
    public Mono<Map<Object, Object>> raw(@PathVariable String userId) {
        return sessions.rawHash(userId);
    }

    @GetMapping("/stats")
    public Mono<StatsResponse> stats() {
        return sessions.stats().map(StatsResponse::of);
    }
}