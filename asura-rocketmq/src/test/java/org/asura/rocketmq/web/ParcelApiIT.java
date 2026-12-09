package org.asura.rocketmq.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.rocketmq.AbstractParcelIT;
import org.asura.test.Wait;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * HTTP 层：真实端口、真实 JSON，验证状态码与错误体是否符合对外约定。
 *
 * <p>不用 MockMvc：这个模块的 IT 都跑在 RANDOM_PORT 的上下文里，切成 MOCK 会再起一个
 * Spring 上下文，等于两个消费者抢同一个消费组，队列被分摊后测试时灵时不灵。</p>
 */
class ParcelApiIT extends AbstractParcelIT {

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    private static String traceBody(int sequence, String status) {
        return "{\"sequence\":%d,\"status\":\"%s\",\"location\":\"南阳中转场\"}".formatted(sequence, status);
    }

    private HttpResponse<String> post(String path, String body) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private HttpResponse<String> get(String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    @DisplayName("上报三条轨迹返回 202，随后能查到完整时间线")
    void shouldAcceptTracesAndExposeTimeline() {
        String waybill = newWaybill();

        for (String status : new String[]{"PICKED_UP", "IN_TRANSIT", "DELIVERED"}) {
            HttpResponse<String> response = post("/api/parcels/" + waybill + "/traces",
                    traceBody(status.equals("PICKED_UP") ? 1 : status.equals("IN_TRANSIT") ? 2 : 3, status));
            assertThat(response.statusCode()).isEqualTo(202);
            assertThat(response.body()).contains("\"tag\":\"TRACE\"");
        }

        AtomicReference<HttpResponse<String>> latest = new AtomicReference<>();
        Wait.until(() -> {
            latest.set(get("/api/parcels/" + waybill));
            return latest.get().statusCode() == 200 && latest.get().body().contains("\"count\":3");
        }, WAIT, "时间线应能查到三条轨迹");

        assertThat(latest.get().body())
                .contains("\"latestStatus\":\"DELIVERED\"")
                .contains("\"waybillNo\":\"" + waybill + "\"");
    }

    @Test
    @DisplayName("EXCEPTION 状态走 /traces 被 400 拒绝，提示改走 /alerts")
    void shouldRejectExceptionOnTraceEndpoint() {
        HttpResponse<String> response = post("/api/parcels/" + newWaybill() + "/traces",
                traceBody(1, "EXCEPTION"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("轨迹不合法").contains("/alerts");
    }

    @Test
    @DisplayName("非 EXCEPTION 状态走 /alerts 被 400 拒绝")
    void shouldRejectNonExceptionOnAlertEndpoint() {
        HttpResponse<String> response = post("/api/parcels/" + newWaybill() + "/alerts",
                traceBody(1, "IN_TRANSIT"));

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("告警接口只接受 EXCEPTION 状态");
    }

    @Test
    @DisplayName("序号为 0 在入参校验阶段被 400 拒绝，不会打到 broker")
    void shouldRejectZeroSequence() {
        HttpResponse<String> response = post("/api/parcels/" + newWaybill() + "/traces",
                "{\"sequence\":0,\"status\":\"PICKED_UP\",\"location\":\"南阳\"}");

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("请求参数不合法");
    }

    @Test
    @DisplayName("未知运单返回 404")
    void shouldReturn404ForUnknownParcel() {
        HttpResponse<String> response = get("/api/parcels/NOT-EXIST-" + newWaybill());

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.body()).contains("运单不存在");
    }

    @Test
    @DisplayName("延迟提醒接口返回 202 并使用 REMINDER 标签")
    void shouldScheduleReminder() {
        HttpResponse<String> response = post("/api/parcels/" + newWaybill() + "/reminders",
                traceBody(1, "IN_TRANSIT"));

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(response.body()).contains("\"tag\":\"REMINDER\"");
    }

    @Test
    @DisplayName("/api/stats 返回计数结构")
    void shouldExposeStats() {
        HttpResponse<String> response = get("/api/stats");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("acceptedTraces").contains("skippedDuplicates").contains("publishedMessages");
    }
}
