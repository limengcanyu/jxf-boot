package org.asura.redis.reactive.web;

import java.util.List;
import org.asura.redis.reactive.service.ProfileService;
import org.asura.redis.reactive.service.RankingService;
import org.asura.redis.reactive.web.dto.ProfileResponse;
import org.asura.redis.reactive.web.dto.RankingEntryResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api")
public class RankingController {

    private final RankingService ranking;
    private final ProfileService profiles;

    public RankingController(RankingService ranking, ProfileService profiles) {
        this.ranking = ranking;
        this.profiles = profiles;
    }

    /**
     * 榜单。
     *
     * <p>{@code top} 用 {@code Integer} 接：{@code null} 才是"没传"，交给服务层给默认值；
     * 传 {@code 0} 或负数由服务层报 400。{@code defaultValue = "0"} 那种写法的后果是
     * {@code ?top=0} 静默返回一整页（`asura-webflux` 的 `?max=0` 同款）。</p>
     *
     * <p>结果是 {@code Mono<List<...>>} 而不是 {@code Flux}：榜单本身被 {@code ranking-size} 限死
     * （默认 100 条），没有流量上的好处，但能保证 ZSet 里某个成员反序列化失败时，
     * 错误发生在写出第一个字节<b>之前</b>——否则状态码已经提交成 200，
     * 客户端拿到半截 JSON 数组还会当成正常响应。</p>
     */
    @GetMapping("/ranking")
    public Mono<List<RankingEntryResponse>> ranking(@RequestParam(required = false) Integer top) {
        return ranking.top(top).map(RankingEntryResponse::of).collectList();
    }

    @GetMapping("/ranking/{userId}")
    public Mono<RankingEntryResponse> scoreOf(@PathVariable String userId) {
        return ranking.of(userId).map(RankingEntryResponse::of);
    }

    @GetMapping("/users/{userId}")
    public Mono<ProfileResponse> profile(@PathVariable String userId) {
        return profiles.find(userId).map(ProfileResponse::of);
    }

    @DeleteMapping("/users/{userId}/cache")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> evict(@PathVariable String userId) {
        return profiles.evict(userId).then();
    }
}