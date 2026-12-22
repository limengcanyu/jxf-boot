package org.asura.sentinel;

import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sentinel 流控的集成验证。
 *
 * <p>原来的 {@code AsuraSentinelApplicationTests} 有三个问题：名字叫 {@code *Tests} 却启动整个 Spring；
 * 硬编码连 {@code http://localhost:8080}（应用自己并没起在 8080，本机被 asura-admin 占着）；
 * 10 个并发请求打完只 {@code System.out.println}，一条断言都没有，所以限流规则写错也永远"通过"。
 * 现在改成 {@code *IT}，用 {@code RANDOM_PORT} 打真实端口。
 *
 * <p>另一处语义：被限流的请求原来由 {@code blockHandler} 返回一段"系统繁忙"文案，HTTP 状态仍是
 * <b>200</b>——网关、埋点、调用方全都以为成功，被拦掉的流量在监控里不存在。现在 blockHandler 抛
 * {@link org.asura.exception.RateLimitedException}，由统一信封翻成 <b>429 + Retry-After</b>，
 * 与 resilience4j 那条链路同一语义，所以这里钉的是状态码。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.active=sentinel")
@AutoConfigureTestRestTemplate
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SentinelFlowControlIT {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    @Order(1)
    void flowRuleIsLoadedForSayHello() {
        List<FlowRule> rules = FlowRuleManager.getRules().stream()
                .filter(rule -> "sayHello".equals(rule.getResource()))
                .toList();
        assertEquals(1, rules.size(), "sayHello 应当且只有一条流控规则");
        assertEquals(RuleConstant.FLOW_GRADE_QPS, rules.getFirst().getGrade(), "应当是 QPS 模式");
        assertEquals(2.0, rules.getFirst().getCount(), "阈值应为 2 QPS");
    }

    @Test
    @Order(2)
    void singleRequestPassesThrough() {
        String body = restTemplate.getForObject("/hello/jessica", String.class);
        assertTrue(body != null && body.startsWith("Hello, jessica"), "未触限流时应返回正常问候，实际：" + body);
    }

    /**
     * 显式 Accept：不写的话客户端会协商到 application/json，{@code String} 返回值变成带引号的
     * JSON 字符串；把通配符放进 Accept 又回到同样结果。只接受 text/plain 与 problem+json。
     */
    private static HttpHeaders textOrProblem() {
        HttpHeaders headers = new HttpHeaders();
        headers.setAccept(List.of(MediaType.TEXT_PLAIN, MediaType.APPLICATION_PROBLEM_JSON));
        return headers;
    }

    @Test
    @Order(3)
    void blocksRequestsBeyondConfiguredQpsWithTooManyRequests() throws Exception {
        int concurrency = 10;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<ResponseEntity<byte[]>>> tasks = java.util.stream.IntStream.range(0, concurrency)
                    .mapToObj(i -> (Callable<ResponseEntity<byte[]>>) () ->
                            restTemplate.exchange("/hello/user" + i, HttpMethod.GET,
                                    new HttpEntity<>(textOrProblem()), byte[].class))
                    .toList();
            List<Future<ResponseEntity<byte[]>>> futures = pool.invokeAll(tasks);
            long blocked = 0;
            for (Future<ResponseEntity<byte[]>> future : futures) {
                ResponseEntity<byte[]> raw = future.get();
                // 429 的 body 是 problem+json，不能用 String.class 提取（本模块字符串转换器只认 text/plain）
                String body = raw.getBody() == null ? "" : new String(raw.getBody(), StandardCharsets.UTF_8);
                ResponseEntity<String> response = ResponseEntity.status(raw.getStatusCode())
                        .headers(raw.getHeaders()).body(body);
                if (response.getStatusCode().value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
                    blocked++;
                    // 被限流必须带退避时长，否则调用方只能盲目重试
                    assertEquals("1", response.getHeaders().getFirst("Retry-After"),
                            "429 必须带 Retry-After 头");
                    assertTrue(response.getBody() != null && response.getBody().contains("请求被限流"),
                            "429 的 body 应是统一信封，实际：" + response.getBody());
                } else {
                    // 没被拦的必须是真·成功，不能是"200 + 系统繁忙文案"
                    assertEquals(HttpStatus.OK, HttpStatus.valueOf(response.getStatusCode().value()));
                    assertTrue(response.getBody() != null && response.getBody().startsWith("Hello, user"),
                            "未被限流的请求应是正常问候，实际：" + response.getBody());
                }
            }
            // QPS 阈值 2，10 个并发里必然有超出部分的被 blockHandler 拦下
            assertTrue(blocked >= 1, "并发 " + concurrency + " 个请求，至少应有 1 个被限流，实际 " + blocked);
        } finally {
            pool.shutdownNow();
        }
    }
}