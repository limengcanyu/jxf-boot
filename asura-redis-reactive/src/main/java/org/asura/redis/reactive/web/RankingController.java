package org.asura.redis.reactive.web;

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
import reactor.core.publisher.Flux;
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

    @GetMapping("/ranking")
    public Flux<RankingEntryResponse> ranking(@RequestParam(defaultValue = "10") int top) {
        return ranking.top(top).map(RankingEntryResponse::of);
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
