package org.asura.mybatisplus.sharding.jdbc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.asura.mybatisplus.sharding.jdbc.testsupport.AbstractShardingIT;
import org.asura.mybatisplus.sharding.jdbc.testsupport.HttpApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 并发同单号：改前实测 6 并发得到 {@code 201 201 409 500 201 201}。
 *
 * <p>两个问题：①4 条写成功（单号在分片表里没有唯一约束，先查后插挡不住并发窗口）；
 * ②那 2 条 500 之后，<b>这个单号以后每次下单都 500</b>——{@code findByOrderNo} 用 {@code selectOne}，
 * 库里一旦有两条同单号就抛 {@code TooManyResultsException}，坏数据把接口永久搞死。</p>
 *
 * <p>改完期望：<b>只允许 201 和 409，一个 500 都不许有</b>；并且重复写完之后再发一次，
 * 必须是 409（而不是 500）。注意这里<b>不能</b>断言"只有一条成功"：单号不是分片键，
 * 落在不同物理表（{@code t_order_0}/{@code t_order_1}）的两条同单号唯一索引管不住，
 * 本模块只是把窗口缩到"同一张物理表内"，见 {@code README} 的已知限制。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConcurrentOrderNoIT extends AbstractShardingIT {

    private static final int CONCURRENCY = 6;

    @DynamicPropertySource
    static void shardingProperties(DynamicPropertyRegistry registry) {
        registerShardingDataSources(registry, "it_concurrent");
    }

    @LocalServerPort
    int port;

    HttpApi api;

    @BeforeEach
    void setUp() {
        api = new HttpApi(port);
    }

    @Test
    void concurrentSameOrderNoNeverAnswers500() throws Exception {
        String orderNo = "IT-CONC-" + System.nanoTime();
        String body = "{\"orderNo\":\"" + orderNo + "\",\"userId\":42,\"amount\":9.99}";

        List<Integer> statuses = fire(body);

        assertThat(statuses).as("并发响应：%s", statuses)
                .doesNotContain(500)
                .allMatch(status -> status == 201 || status == 409);
        assertThat(statuses).filteredOn(status -> status == 201).isNotEmpty();

        // 关键一条：脏数据（同单号多行）之后，这个单号仍然可用——必须 409，不能 500
        HttpApi.Response resend = api.post("/api/orders",
                "{\"orderNo\":\"" + orderNo + "\",\"userId\":42,\"amount\":9.99}");
        assertThat(resend.status()).as("重复写之后再发：%s", resend.body()).isEqualTo(409);
        assertThat(resend.isProblemJson()).isTrue();
    }

    @Test
    void concurrentDifferentOrderNoAllSucceed() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int index = 0; index < CONCURRENCY; index++) {
                String body = "{\"orderNo\":\"IT-CONC-OK-" + System.nanoTime() + "-" + index
                        + "\",\"userId\":43,\"amount\":1.00}";
                futures.add(pool.submit(() -> {
                    start.await();
                    return api.post("/api/orders", body).status();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            assertThat(statuses).containsOnly(201);
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> fire(String body) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Integer>> futures = new ArrayList<>();
            for (int index = 0; index < CONCURRENCY; index++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return api.post("/api/orders", body).status();
                }));
            }
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(30, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }
}
