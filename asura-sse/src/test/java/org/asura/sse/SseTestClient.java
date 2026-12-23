package org.asura.sse;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 测试用的 SSE 客户端。
 * <p>
 * 用 JDK {@link HttpClient} 直接读流，而不是 MockMvc：SSE 的价值全在"连接一直挂着、按行推送"，
 * 切片测试模拟不出这一点。读流必须放到独立线程，否则 {@code readLine()} 会把测试线程挂住。
 */
final class SseTestClient implements AutoCloseable {

    /** 一个客户端复用连接池：每次 open 都 new 一个且从不 close，几十条用例下来对端就开始拒连。 */
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final BlockingQueue<String> lines = new LinkedBlockingQueue<>();
    private final HttpResponse<InputStream> response;
    private final Thread reader;

    private SseTestClient(HttpResponse<InputStream> response) {
        this.response = response;
        this.reader = new Thread(() -> {
            try (BufferedReader bufferedReader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = bufferedReader.readLine()) != null) {
                    lines.add(line);
                }
            } catch (IOException ex) {
                // 连接被关闭时 readLine 抛 IOException，属于正常结束路径
            }
        }, "sse-test-reader");
        this.reader.setDaemon(true);
        this.reader.start();
    }

    static SseTestClient open(int port, String clientId, Long lastEventId, String channel) throws Exception {
        StringBuilder uri = new StringBuilder("http://localhost:").append(port)
                .append("/api/events/").append(clientId);
        if (channel != null) {
            uri.append("?channel=").append(channel);
        }
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(uri.toString()))
                .header("Accept", "text/event-stream")
                .timeout(Duration.ofSeconds(10))
                .GET();
        if (lastEventId != null) {
            builder.header("Last-Event-ID", Long.toString(lastEventId));
        }
        HttpResponse<InputStream> response = HTTP
                .send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        return new SseTestClient(response);
    }

    int statusCode() {
        return response.statusCode();
    }

    String contentType() {
        return response.headers().firstValue("Content-Type").orElse("");
    }

    /**
     * 读下一个事件块（以空行结束）。心跳是注释行，单独标记出来。
     */
    Block nextBlock(Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        String id = null;
        String event = null;
        StringBuilder data = new StringBuilder();
        boolean comment = false;

        while (System.nanoTime() < deadline) {
            String line = poll(Math.max(0, deadline - System.nanoTime()));
            if (line == null) {
                break;
            }
            if (line.isEmpty()) {
                if (id != null || event != null || data.length() > 0 || comment) {
                    return new Block(id, event, data.toString(), comment);
                }
                continue;
            }
            if (line.startsWith(":")) {
                comment = true;
            } else if (line.startsWith("id:")) {
                id = line.substring(3).trim();
            } else if (line.startsWith("event:")) {
                event = line.substring(6).trim();
            } else if (line.startsWith("data:")) {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(line.substring(5).trim());
            }
        }
        throw new AssertionError("在 " + timeout.toMillis() + "ms 内没有收到完整的 SSE 事件块");
    }

    /**
     * 一直读到满足条件的事件块为止，跳过心跳与无关事件。
     */
    Block awaitBlock(java.util.function.Predicate<Block> matcher, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            Block block = nextBlock(Duration.ofNanos(Math.max(1_000_000, deadline - System.nanoTime())));
            if (matcher.test(block)) {
                return block;
            }
        }
        throw new AssertionError("在 " + timeout.toMillis() + "ms 内没有等到符合条件的事件");
    }

    private String poll(long nanos) {
        try {
            return lines.poll(Math.max(1, nanos), TimeUnit.NANOSECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    @Override
    public void close() {
        try {
            response.body().close();
        } catch (IOException ignored) {
            // 已经断开
        }
        reader.interrupt();
    }

    /**
     * 一个事件块。
     */
    record Block(String id, String event, String data, boolean comment) {
    }
}