package org.asura.webflux.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.asura.webflux.web.dto.DiagnosisResponse;
import org.asura.webflux.web.dto.RoomSummaryResponse;
import org.asura.webflux.web.dto.RoomViewResponse;
import org.asura.webflux.web.dto.SensorReadingResponse;
import org.asura.webflux.web.dto.StreamStatsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

/**
 * 真起 Netty（RANDOM_PORT），所有请求都走真实 HTTP，不做 mock。
 *
 * <p>把采样间隔压到 10ms 是为了让"默认推 10 条"、"上限 100 条"这类断言在一两秒内跑完，
 * 不用为了等 100ms 的采样节奏把测试拖长十倍。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "asura.webflux.interval-millis=10")
class StreamApiIT {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @LocalServerPort
    private int port;

    @Value("${asura.webflux.max-events-limit}")
    private int maxEventsLimit;

    private WebClient client;

    @BeforeEach
    void setUp() {
        client = WebClient.builder().baseUrl("http://localhost:" + port).build();
    }

    @Test
    void streamResponseTellsCachesAndProxiesNotToBuffer() {
        // 中间缓存会按默认策略缓存 200；Nginx 默认 proxy_buffering on 会攒够一批才下发。
        // 这两个头是把"连上了却没有事件"挡在部署之前的地方。
        var headers = client.get()
                .uri("/api/rooms/nj-1/stream?max=1")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .toBodilessEntity()
                .block(TIMEOUT)
                .getHeaders();

        assertThat(headers.getFirst("Cache-Control")).contains("no-cache");
        assertThat(headers.getFirst("X-Accel-Buffering")).isEqualTo("no");
    }

    @Test
    void streamHeaderReportsEffectiveEventCount() {
        // max=100000 被截到上限时，客户端只能靠数数去猜"推完了还是被砍了"；头里写明生效条数
        var headers = client.get()
                .uri("/api/rooms/nj-1/stream?max=100000")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .toBodilessEntity()
                .block(TIMEOUT)
                .getHeaders();

        assertThat(headers.getFirst("X-Max-Events")).isEqualTo(Integer.toString(maxEventsLimit));
    }

    @Test
    void streamsRequestedNumberOfEvents() {
        List<SensorReadingResponse> events = client.get()
                .uri("/api/rooms/nj-1/stream?max=3")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .bodyToFlux(SensorReadingResponse.class)
                .collectList()
                .block(TIMEOUT);

        assertThat(events).hasSize(3);
        assertThat(events).allSatisfy(event -> {
            assertThat(event.roomId()).isEqualTo("nj-1");
            assertThat(event.atEpochMilli()).isPositive();
        });
    }

    @Test
    void stopsAtDefaultLimitWhenMaxOmitted() {
        List<SensorReadingResponse> events = client.get()
                .uri("/api/rooms/nj-2/stream")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .bodyToFlux(SensorReadingResponse.class)
                .collectList()
                .block(TIMEOUT);

        // 不传 max 时取 default-max-events（10），否则 curl 永远收不到结束
        assertThat(events).hasSize(10);
    }

    @Test
    void capsRequestedMaxAtConfiguredLimit() {
        List<SensorReadingResponse> events = client.get()
                .uri("/api/rooms/nj-1/stream?max=" + (maxEventsLimit + 500))
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .bodyToFlux(SensorReadingResponse.class)
                .collectList()
                .block(TIMEOUT);

        assertThat(events).hasSize(maxEventsLimit);
    }

    @Test
    void rejectsStreamForUnknownRoom() {
        WebClientResponseException.NotFound error = (WebClientResponseException.NotFound) org.assertj.core.api.Assertions
                .catchThrowableOfType(
                        () -> client.get().uri("/api/rooms/xx-9/stream")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .retrieve()
                                .bodyToFlux(SensorReadingResponse.class)
                                .collectList()
                                .block(TIMEOUT),
                        WebClientResponseException.NotFound.class);

        assertThat(error.getResponseBodyAsString()).contains("ROOM_NOT_FOUND");
    }

    @Test
    void listsConfiguredRooms() {
        List<RoomViewResponse> rooms = client.get().uri("/api/rooms")
                .retrieve()
                .bodyToFlux(RoomViewResponse.class)
                .collectList()
                .block(TIMEOUT);

        assertThat(rooms).extracting(RoomViewResponse::roomId).containsExactly("nj-1", "nj-2", "sh-1");
        assertThat(rooms).filteredOn(RoomViewResponse::degradedExpected)
                .extracting(RoomViewResponse::roomId).containsExactly("sh-1");
    }

    @Test
    void summarizesFastRoomAsLive() {
        RoomSummaryResponse summary = client.get().uri("/api/rooms/nj-1/summary")
                .retrieve()
                .bodyToMono(RoomSummaryResponse.class)
                .block(TIMEOUT);

        assertThat(summary.source()).isEqualTo("LIVE");
        assertThat(summary.overheating()).isFalse();
    }

    @Test
    void degradesSlowRoomWithoutFailingTheRequest() {
        RoomSummaryResponse summary = client.get().uri("/api/rooms/sh-1/summary")
                .retrieve()
                .bodyToMono(RoomSummaryResponse.class)
                .block(TIMEOUT);

        assertThat(summary.source()).isEqualTo("DEGRADED");
        assertThat(summary.celsius()).isEqualTo(25.0);
    }

    @Test
    void runsBlockingDiagnosisOnElasticScheduler() {
        DiagnosisResponse diagnosis = client.get().uri("/api/rooms/nj-1/diagnose")
                .retrieve()
                .bodyToMono(DiagnosisResponse.class)
                .block(TIMEOUT);

        assertThat(diagnosis.threadName()).startsWith("boundedElastic");
        assertThat(diagnosis.onEventLoop()).isFalse();
    }

    @Test
    void rejectsNonNumericMaxWithCode() {
        WebClientResponseException.BadRequest error = (WebClientResponseException.BadRequest) org.assertj.core.api.Assertions
                .catchThrowableOfType(
                        () -> client.get().uri("/api/rooms/nj-1/stream?max=abc")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .retrieve()
                                .bodyToFlux(SensorReadingResponse.class)
                                .collectList()
                                .block(TIMEOUT),
                        WebClientResponseException.BadRequest.class);

        // 默认实现会回一个没有 code 的 RFC 9457 体，客户端按 code 分支就落空了
        assertThat(error.getResponseBodyAsString()).contains("INVALID_ARGUMENT");
    }

    @Test
    void exposesProducerLiveness() {
        StreamStatsResponse stats = stats();

        assertThat(stats.producerAlive()).isTrue();
        assertThat(stats.productionFailures()).isZero();
    }

    @Test
    void actuatorHealthHidesComponentDetails() {
        String body = client.get().uri("/actuator/health")
                .retrieve().bodyToMono(String.class).block(TIMEOUT);

        assertThat(body).contains("\"status\":\"UP\"");
        // show-details: never —— 匿名请求不该看到磁盘、连接池之类的明细
        assertThat(body).doesNotContain("components").doesNotContain("diskSpace");
    }

    @Test
    void countsSubscriptionsAndLeavesNoSubscriberBehind() {
        StreamStatsResponse before = stats();

        client.get().uri("/api/rooms/nj-1/stream?max=2")
                .accept(MediaType.TEXT_EVENT_STREAM)
                .retrieve()
                .bodyToFlux(SensorReadingResponse.class)
                .collectList()
                .block(TIMEOUT);

        StreamStatsResponse after = stats();

        assertThat(after.totalSubscriptions() - before.totalSubscriptions()).isEqualTo(1L);
        assertThat(after.closedSubscriptions() - before.closedSubscriptions()).isEqualTo(1L);
        assertThat(after.activeSubscribers()).isZero();
    }

    @Test
    void rejectsZeroMaxInsteadOfSilentlyStreamingTen() {
        // ?max=0 曾被当成"没传"，于是明确要 0 条的客户端收到 10 条；现在必须是 400
        WebClientResponseException.BadRequest error = (WebClientResponseException.BadRequest) org.assertj.core.api.Assertions
                .catchThrowableOfType(
                        () -> client.get().uri("/api/rooms/nj-1/stream?max=0")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .retrieve()
                                .bodyToFlux(SensorReadingResponse.class)
                                .collectList()
                                .block(TIMEOUT),
                        WebClientResponseException.BadRequest.class);

        assertThat(error.getResponseBodyAsString())
                .contains("INVALID_ARGUMENT")
                .contains("max 必须是正整数");
    }

    @Test
    void rejectsNegativeMax() {
        WebClientResponseException.BadRequest error = (WebClientResponseException.BadRequest) org.assertj.core.api.Assertions
                .catchThrowableOfType(
                        () -> client.get().uri("/api/rooms/nj-1/stream?max=-3")
                                .accept(MediaType.TEXT_EVENT_STREAM)
                                .retrieve()
                                .bodyToFlux(SensorReadingResponse.class)
                                .collectList()
                                .block(TIMEOUT),
                        WebClientResponseException.BadRequest.class);

        assertThat(error.getResponseBodyAsString()).contains("INVALID_ARGUMENT");
    }

    @Test
    void doesNotMarkFastRoomsAsDegraded() {
        List<RoomViewResponse> rooms = client.get().uri("/api/rooms")
                .retrieve()
                .bodyToFlux(RoomViewResponse.class)
                .collectList()
                .block(TIMEOUT);

        // degradedExpected 与 /summary 的 source 必须自洽：慢机房才是 DEGRADED 候选
        assertThat(rooms).filteredOn(RoomViewResponse::degradedExpected)
                .extracting(RoomViewResponse::roomId).containsExactly("sh-1");
    }

    @Test
    void unknownPathReturnsProblemDetailInsteadOfDefaultBody() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/nope-" + System.nanoTime(), null,
                MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("NOT_FOUND").contains("资源不存在");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void unsupportedMethodReturnsProblemDetailWithSupportedMethods() {
        ResponseEntity<String> response = exchange(HttpMethod.PUT, "/api/rooms/nj-1/summary", null,
                MediaType.APPLICATION_JSON);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(response.getBody()).contains("METHOD_NOT_ALLOWED").contains("GET");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void unsatisfiableAcceptReturnsProblemDetail() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/rooms", null,
                MediaType.APPLICATION_XML);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_ACCEPTABLE);
        assertThat(response.getBody()).contains("NOT_ACCEPTABLE");
        assertThat(response.getBody()).doesNotContain("timestamp");
    }

    @Test
    void nonNumericMaxIsReportedAsInvalidParameter() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/rooms/nj-1/stream?max=abc", null,
                MediaType.TEXT_EVENT_STREAM);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("\"parameter\":\"max\"").contains("abc");
        assertThat(response.getBody()).doesNotContain("For input string");
    }

    @Test
    void zeroMaxIsRejectedInsteadOfReturningDefaultPage() {
        ResponseEntity<String> response = exchange(HttpMethod.GET, "/api/rooms/nj-1/stream?max=0", null,
                MediaType.TEXT_EVENT_STREAM);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).contains("max 必须是正整数，实际 0");
    }

    /** 发一个原始请求，拿状态码 + 原始 body（错误信封要断言形状，不能反序列化成 DTO）。 */
    private ResponseEntity<String> exchange(HttpMethod method, String uri, String body, MediaType accept) {
        WebClient.RequestHeadersSpec<?> request = client.method(method).uri(uri).accept(accept);
        if (body != null) {
            request = ((WebClient.RequestBodySpec) request).contentType(MediaType.APPLICATION_JSON).bodyValue(body);
        }
        return request.exchangeToMono(response -> response.toEntity(String.class)).block(TIMEOUT);
    }

    private StreamStatsResponse stats() {
        return client.get().uri("/api/stats")
                .retrieve()
                .bodyToMono(StreamStatsResponse.class)
                .block(TIMEOUT);
    }
}
