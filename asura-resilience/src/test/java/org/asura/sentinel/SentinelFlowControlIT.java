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
 * 现在改成 {@code *IT}，用 {@code RANDOM_PORT} 打真实端口，并把"被限流"变成可断言的文案。
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.profiles.active=sentinel")
@AutoConfigureTestRestTemplate
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class SentinelFlowControlIT {

    private static final String BUSY_MESSAGE = "系统繁忙";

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

    @Test
    @Order(3)
    void blocksRequestsBeyondConfiguredQps() throws Exception {
        int concurrency = 10;
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        try {
            List<Callable<String>> tasks = java.util.stream.IntStream.range(0, concurrency)
                    .mapToObj(i -> (Callable<String>) () ->
                            restTemplate.getForObject("/hello/user" + i, String.class))
                    .toList();
            List<Future<String>> futures = pool.invokeAll(tasks);
            long blocked = 0;
            for (Future<String> future : futures) {
                String body = future.get();
                if (body != null && body.contains(BUSY_MESSAGE)) {
                    blocked++;
                }
            }
            // QPS 阈值 2，10 个并发里必然有超出部分的被 blockHandler 拦下
            assertTrue(blocked >= 1, "并发 " + concurrency + " 个请求，至少应有 1 个被限流，实际 " + blocked);
        } finally {
            pool.shutdownNow();
        }
    }
}
