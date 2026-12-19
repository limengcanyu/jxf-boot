package org.asura.webflux.web;

import java.util.List;
import org.asura.webflux.config.WebfluxProperties;
import org.asura.webflux.service.DiagnosisService;
import org.asura.webflux.service.RoomAggregator;
import org.asura.webflux.service.RoomCatalog;
import org.asura.webflux.web.dto.DiagnosisResponse;
import org.asura.webflux.web.dto.RoomSummaryResponse;
import org.asura.webflux.web.dto.RoomViewResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    private final RoomCatalog catalog;
    private final RoomAggregator aggregator;
    private final DiagnosisService diagnosisService;
    private final WebfluxProperties properties;

    public RoomController(RoomCatalog catalog, RoomAggregator aggregator,
            DiagnosisService diagnosisService, WebfluxProperties properties) {
        this.catalog = catalog;
        this.aggregator = aggregator;
        this.diagnosisService = diagnosisService;
        this.properties = properties;
    }

    @GetMapping
    public Flux<RoomViewResponse> rooms() {
        int timeout = (int) properties.downstreamTimeoutMillis();
        return Flux.fromIterable(catalog.all()).map(profile -> RoomViewResponse.of(profile, timeout));
    }

    @GetMapping("/{roomId}")
    public Mono<RoomViewResponse> room(@PathVariable String roomId) {
        int timeout = (int) properties.downstreamTimeoutMillis();
        return Mono.just(catalog.require(roomId)).map(profile -> RoomViewResponse.of(profile, timeout));
    }

    /** 并行聚合 + 超时降级。慢机房（sh-1）会返回 source=DEGRADED。 */
    @GetMapping("/{roomId}/summary")
    public Mono<RoomSummaryResponse> summary(@PathVariable String roomId) {
        return aggregator.summarize(roomId)
                .map(summary -> RoomSummaryResponse.of(catalog.require(roomId), summary));
    }

    /** 阻塞调用的正确位置：boundedElastic，而不是 event loop。 */
    @GetMapping("/{roomId}/diagnose")
    public Mono<DiagnosisResponse> diagnose(@PathVariable String roomId) {
        return diagnosisService.inspect(roomId).map(DiagnosisResponse::of);
    }
}
