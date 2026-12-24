package org.asura.caffeine.service;

import org.asura.caffeine.dto.UserDTO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 原生 Caffeine 的关键语义：二次命中不加载、并发未命中只加载一次、驱逐后重新加载。
 */
class UserCacheServiceTest {

    @Test
    @DisplayName("同一个 key 第二次直接命中，不再回源")
    void secondGetHitsCache() {
        UserCacheService service = new UserCacheService();

        UserDTO first = service.get(1L);
        UserDTO second = service.get(1L);

        assertThat(second).isSameAs(first);
        assertThat(service.loadCount()).isEqualTo(1);
        assertThat(service.stats().hitCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("回源真的会等 latencyMillis：睡眠被删掉时并发窗口撑不开，单飞用例就变成了假并发")
    void loadWaitsForConfiguredLatency() {
        UserCacheService service = new UserCacheService(300);

        long begin = System.nanoTime();
        UserDTO user = service.get(1L);
        long elapsedMillis = (System.nanoTime() - begin) / 1_000_000;

        assertThat(user.getUserId()).isEqualTo(1L);
        assertThat(elapsedMillis)
                .as("只断下界：配 300ms 就要求至少 250ms，反方向断上界才会在 CI 上抖")
                .isGreaterThanOrEqualTo(250);
    }

    @Test
    @DisplayName("并发未命中同一 key 时只有一次回源（单飞）")
    void concurrentMissLoadsOnce() throws Exception {
        UserCacheService service = new UserCacheService(50);
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UserDTO>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return service.get(42L);
            }));
        }
        start.countDown();

        for (Future<UserDTO> future : futures) {
            assertThat(future.get(2, TimeUnit.SECONDS).getUserId()).isEqualTo(42L);
        }
        pool.shutdownNow();

        assertThat(service.loadCount()).as("8 个线程抢同一个 key，只应回源一次").isEqualTo(1);
    }

    @Test
    @DisplayName("移除缓存后再次访问会重新回源")
    void removeForcesReload() {
        UserCacheService service = new UserCacheService();
        service.get(7L);
        service.remove(7L);
        service.get(7L);

        assertThat(service.loadCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("put 直接写入，读的时候不回源")
    void putSkipsLoader() {
        UserCacheService service = new UserCacheService();
        UserDTO preset = new UserDTO(5L, "预热用户", 30, "13500135000");

        service.put(5L, preset);

        assertThat(service.get(5L)).isSameAs(preset);
        assertThat(service.loadCount()).isZero();
    }

    @Test
    @DisplayName("clear 清空全部 key，之后每个 key 都要重新回源")
    void clearInvalidatesEverything() {
        UserCacheService service = new UserCacheService();
        service.get(1L);
        service.get(2L);
        assertThat(service.loadCount()).isEqualTo(2);

        service.clear();

        service.get(1L);
        assertThat(service.loadCount()).as("clear 之后必须重新回源").isEqualTo(3);
    }

    @Test
    @DisplayName("回源过程被中断：仍返回数据，但把中断标记还给线程")
    void interruptedLoadRestoresFlag() throws Exception {
        // 回源耗时 300ms：只要线程进 sleep 时带着中断标记，sleep 就会立刻抛 InterruptedException
        UserCacheService service = new UserCacheService(300);
        AtomicReference<UserDTO> loaded = new AtomicReference<>();
        AtomicReference<Boolean> interruptedFlag = new AtomicReference<>();

        Thread worker = new Thread(() -> {
            Thread.currentThread().interrupt();
            loaded.set(service.get(10L));
            interruptedFlag.set(Thread.currentThread().isInterrupted());
        });
        worker.start();
        worker.join(3_000);

        assertThat(loaded.get()).as("中断不该让回源返回 null").isNotNull();
        assertThat(loaded.get().getUserId()).isEqualTo(10L);
        assertThat(interruptedFlag.get()).as("中断标记必须保留，否则调用方无法知道被要求停止").isTrue();
    }
}
