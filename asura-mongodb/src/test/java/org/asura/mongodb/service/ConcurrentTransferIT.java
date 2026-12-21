package org.asura.mongodb.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.asura.mongodb.domain.Product;
import org.asura.mongodb.repository.ProductRepository;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;

/**
 * 并发转移同一对商品时，失败必须是"可重试的冲突"，不能是"没预料到的异常"。
 *
 * <p>这条测试的来历：12 并发打同一对商品实测 2 个 200、10 个 500。堆栈里是
 * {@code DataIntegrityViolationException: ... error 112 (WriteConflict) ... errorLabels:
 * ["TransientTransactionError"]}——Spring 把事务写冲突翻译成 DataIntegrityViolationException，
 * 而不是 {@code OptimisticLockingFailureException}，所以"乐观锁"那个处理器永远接不到它，
 * 客户端被引导去联系运维。
 *
 * <p>断言两件事：①失败的类型只能是这两种可重试冲突；②钱不漏——源减多少目标就加多少。
 */
@SpringBootTest
class ConcurrentTransferIT extends AbstractMongoIntegrationTest {

    private static final int THREADS = 8;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void setUp() {
        productRepository.deleteAll();
    }

    @Test
    @DisplayName("8 并发转移：失败都是可重试冲突，且库存总量守恒")
    void concurrentTransferFailsFastWithRetryableConflict() throws Exception {
        Product source = productRepository.save(
                new Product("并发源", "外设", new BigDecimal("10.00"), 100, List.of()));
        Product target = productRepository.save(
                new Product("并发目标", "外设", new BigDecimal("10.00"), 0, List.of()));

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            Callable<String> task = () -> {
                start.await(5, TimeUnit.SECONDS);
                try {
                    inventoryService.transfer(source.getId(), target.getId(), 1);
                    return "OK";
                } catch (OptimisticLockingFailureException | DataIntegrityViolationException e) {
                    return "CONFLICT";
                } catch (RuntimeException e) {
                    return "UNEXPECTED:" + e.getClass().getSimpleName();
                }
            };
            futures.add(pool.submit(task));
        }
        start.countDown();

        AtomicInteger ok = new AtomicInteger();
        List<String> unexpected = new ArrayList<>();
        for (Future<String> future : futures) {
            String result = future.get(60, TimeUnit.SECONDS);
            if ("OK".equals(result)) {
                ok.incrementAndGet();
            } else if (!"CONFLICT".equals(result)) {
                unexpected.add(result);
            }
        }
        pool.shutdownNow();

        assertThat(unexpected).as("并发冲突必须翻译成可重试冲突，不能是别的异常").isEmpty();
        assertThat(ok.get()).isPositive();

        int from = productRepository.findById(source.getId()).orElseThrow().getStock();
        int to = productRepository.findById(target.getId()).orElseThrow().getStock();
        assertThat(from + to).as("转移前后总量必须守恒").isEqualTo(100);
        assertThat(to).as("成功次数与目标库存必须一致").isEqualTo(ok.get());
    }
}