package org.asura.disruptor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.asura.disruptor.service.MessagePublisher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 真 Tomcat 上的行为。
 *
 * <p>为什么非要起真服务器：{@code ProducerType} 配成 {@code SINGLE} 时，单线程发布
 * 一切正常（{@code DisruptorControllerTest} 那种一条一条发的走法照样绿），
 * 只有多个请求线程同时写环才会暴露序号冲突。所以这里必须并发打 HTTP，
 * 再核对"发出去多少、消费了多少、id 有没有重复"。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DisruptorEndpointsIT {

    @LocalServerPort
    private int port;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    @DisplayName("发布返回 202，消费是异步的：stats 稍后才追上")
    void publishReturns202AndConsumesEventually() throws Exception {
        long processedBefore = stats().get("processed").asLong();

        HttpResponse<String> response = post("{\"type\":\"order\",\"payload\":\"hello\"}");

        assertThat(response.statusCode()).isEqualTo(202);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("status").asText()).isEqualTo("accepted");
        assertThat(body.get("id").asLong()).isPositive();

        awaitProcessed(processedBefore + 1);
    }

    @Test
    @DisplayName("type 为 null 与空白都返回 400，不把无类型消息塞进环")
    void invalidTypeIs400() throws Exception {
        HttpResponse<String> nullType = post("{\"payload\":\"hello\"}");
        assertThat(nullType.statusCode()).isEqualTo(400);
        assertThat(mapper.readTree(nullType.body()).get("error").asText()).isEqualTo("bad-request");

        HttpResponse<String> blankType = post("{\"type\":\"   \",\"payload\":\"hello\"}");
        assertThat(blankType.statusCode()).isEqualTo(400);
    }

    @Test
    @DisplayName("超长 payload / type 在 400 被拒，不进环、不占堆")
    void oversizedPayloadIs400() throws Exception {
        // 改前：这样的请求直接拿到 202。环 1024 个槽会在被覆盖前一直持有 payload，
        // 一条 5MB 就是 5GB 的量级，堆在没人察觉的时候被吃掉
        String giant = "x".repeat(MessagePublisher.MAX_PAYLOAD_LENGTH + 1);
        HttpResponse<String> big = post("{\"type\":\"order\",\"payload\":\"" + giant + "\"}");
        assertThat(big.statusCode()).isEqualTo(400);
        JsonNode bigBody = mapper.readTree(big.body());
        assertThat(bigBody.get("error").asText()).isEqualTo("bad-request");
        assertThat(bigBody.get("message").asText()).contains("payload 过长");

        String longType = "t".repeat(MessagePublisher.MAX_TYPE_LENGTH + 1);
        HttpResponse<String> badType = post("{\"type\":\"" + longType + "\",\"payload\":\"p\"}");
        assertThat(badType.statusCode()).isEqualTo(400);
        assertThat(mapper.readTree(badType.body()).get("message").asText()).contains("type 过长");
    }

    @Test
    @DisplayName("八个请求线程并发发布 200 条：一条不丢、id 不重复")
    void concurrentPublishersLoseNothing() throws Exception {
        int threads = 8;
        int perThread = 25;
        long processedBefore = stats().get("processed").asLong();
        Set<Long> allIds = ConcurrentHashMap.newKeySet();

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int worker = t;
                tasks.add(() -> {
                    long previous = 0;
                    for (int i = 0; i < perThread; i++) {
                        HttpResponse<String> response = post(
                                "{\"type\":\"order\",\"payload\":\"w" + worker + "-" + i + "\"}");
                        assertThat(response.statusCode()).isEqualTo(202);
                        long id = mapper.readTree(response.body()).get("id").asLong();
                        assertThat(id).as("id 必须单调递增").isGreaterThan(previous);
                        previous = id;
                        allIds.add(id);
                    }
                    return null;
                });
            }
            for (Future<Void> future : pool.invokeAll(tasks)) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(allIds).as("id 全被 Unique，重复说明发了两次或 AtomicLong 失效").hasSize(threads * perThread);
        awaitProcessed(processedBefore + threads * perThread);
    }

    @Test
    @DisplayName("type=fail 计入 failed，且后续消息继续被消费")
    void failedMessageDoesNotStopPipeline() throws Exception {
        long failedBefore = stats().get("failed").asLong();
        long processedBefore = stats().get("processed").asLong();

        assertThat(post("{\"type\":\"fail\",\"payload\":\"x\"}").statusCode()).isEqualTo(202);
        assertThat(post("{\"type\":\"order\",\"payload\":\"after-fail\"}").statusCode()).isEqualTo(202);

        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            JsonNode now = stats();
            if (now.get("failed").asLong() > failedBefore && now.get("processed").asLong() > processedBefore) {
                assertThat(now.get("failed").asLong() - failedBefore).isEqualTo(1);
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("失败消息之后链路停了：" + stats());
    }

    @Test
    @DisplayName("路径不存在：404 仍是 {error,message}，且不是英文 Not Found、不带 timestamp")
    void unknownPathUsesSameEnvelope() throws Exception {
        HttpResponse<String> response = send("GET", "/api/nope", null, null);

        assertThat(response.statusCode()).isEqualTo(404);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("error").asText()).isEqualTo("not-found");
        assertThat(body.get("message").asText()).isEqualTo("资源不存在：/api/nope");
        // 改前这里回的是 Spring 默认体 {"timestamp","status","error":"Not Found","path"}
        assertThat(body.get("timestamp")).isNull();
        assertThat(body.get("path")).isNull();
    }

    @Test
    @DisplayName("动词不对：405 仍是 {error,message}，并说明该路径支持什么")
    void wrongMethodUsesSameEnvelope() throws Exception {
        HttpResponse<String> response = send("DELETE", "/api/disruptor/stats", null, null);

        assertThat(response.statusCode()).isEqualTo(405);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("error").asText()).isEqualTo("method-not-allowed");
        assertThat(body.get("message").asText()).contains("DELETE").contains("GET");
    }

    @Test
    @DisplayName("Content-Type 不对：415 仍是 {error,message}，点名收到的类型")
    void wrongContentTypeUsesSameEnvelope() throws Exception {
        HttpResponse<String> response = send("POST", "/api/disruptor/messages", "hi", "text/plain");

        assertThat(response.statusCode()).isEqualTo(415);
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("error").asText()).isEqualTo("unsupported-media-type");
        assertThat(body.get("message").asText()).contains("text/plain");
    }

    @Test
    @DisplayName("Accept 满足不了：406 的 body 不再是空的")
    void notAcceptableCarriesBody() throws Exception {
        HttpResponse<String> response = send("GET", "/api/disruptor/stats", null, null, "text/plain");

        assertThat(response.statusCode()).isEqualTo(406);
        // 改前这条是 406 + 空 body：错误响应自己也要协商，客户端不收 JSON 就一层层失败
        JsonNode body = mapper.readTree(response.body());
        assertThat(body.get("error").asText()).isEqualTo("not-acceptable");
        assertThat(body.get("message").asText()).contains("无法满足");
    }

    @Test
    @DisplayName("stats 的容量字段取自环本身")
    void statsReflectRingBuffer() throws Exception {
        JsonNode stats = stats();
        assertThat(stats.get("bufferSize").asInt()).isEqualTo(1024);
        assertThat(stats.get("remainingCapacity").asLong()).isBetween(0L, 1024L);
    }

    private void awaitProcessed(long expected) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (stats().get("processed").asLong() >= expected) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("等待消费超时，期望 processed >= " + expected + "，实际 " + stats());
    }

    private HttpResponse<String> post(String json) throws Exception {
        return send("POST", "/api/disruptor/messages", json, "application/json");
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType)
            throws Exception {
        return send(method, path, body, contentType, null);
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType, String accept)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if (accept != null) {
            builder.header("Accept", accept);
        }
        builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode stats() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/api/disruptor/stats"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return mapper.readTree(response.body());
    }

}