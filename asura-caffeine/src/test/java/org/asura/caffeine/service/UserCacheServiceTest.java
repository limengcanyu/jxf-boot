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
}
