package org.asura.caffeine;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.exception.ResourceNotFoundException;
import org.asura.caffeine.repository.GoodsRepository;
import org.asura.caffeine.repository.UserRepository;
import org.asura.caffeine.service.BizDataService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 注解式缓存必须经过 Spring 代理才能生效，所以用容器测试验证：
 * {@code @Cacheable} 命中、{@code @CachePut} 覆盖、{@code @CacheEvict} 清除，
 * 以及"查不到"这条路径既不写缓存、也不把 null 交给调用方（现在抛 404）。
 *
 * <p>用例之间共享同一个 Spring 上下文，缓存和 loadCount 都是全局状态，
 * 所以每条用例前都要清缓存 + 归零计数，否则断言成立与否取决于执行顺序。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class CacheAnnotationIT {

    @Autowired
    private BizDataService bizDataService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private GoodsRepository goodsRepository;

    @Autowired
    private CacheManager cacheManager;

    @BeforeEach
    void resetState() {
        cacheManager.getCache(CaffeineCacheConfig.USER).clear();
        cacheManager.getCache(CaffeineCacheConfig.GOODS).clear();
        // @CacheEvict 的用例会真的把用户从"库"里删掉，不恢复的话下一条用例就查不到人了
        userRepository.save(new UserDTO(2L, "李四", 35, "13900139000"));
        userRepository.resetLoadCount();
        goodsRepository.resetLoadCount();
    }

    @Test
    @DisplayName("连续两次查询只打一次库")
    void cacheableHitsOnSecondCall() {
        bizDataService.getUserById(1L);
        bizDataService.getUserById(1L);

        assertThat(userRepository.loadCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("@CachePut 更新后缓存里是新值，且不需要重新回源")
    void cachePutReplacesValue() {
        bizDataService.getUserById(2L);
        bizDataService.updateUser(new UserDTO(2L, "改名后的用户", 30, "13900139000"));

        UserDTO cached = bizDataService.getUserById(2L);

        assertThat(cached.getUserName()).isEqualTo("改名后的用户");
        assertThat(userRepository.loadCount()).as("第一次回源，CachePut 之后不该再回源").isEqualTo(1);
    }

    @Test
    @DisplayName("@CacheEvict 删除后再次查询会重新回源，并抛 404 异常")
    void cacheEvictForcesReload() {
        assertThat(bizDataService.getUserById(2L)).isNotNull();
        bizDataService.deleteUser(2L);

        assertThatThrownBy(() -> bizDataService.getUserById(2L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("用户不存在：2");
        assertThat(userRepository.loadCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("查不到的 id 每次回源并抛 404，缓存里绝不留下空值")
    void nullResultIsNotCached() {
        assertThatThrownBy(() -> bizDataService.getUserById(404L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> bizDataService.getUserById(404L))
                .isInstanceOf(ResourceNotFoundException.class);

        // 空结果一旦被缓存，第二次就停在 1 次回源；这里是 2 次，说明异常路径没有写缓存
        assertThat(userRepository.loadCount()).isEqualTo(2);
        assertThat(cacheManager.getCache(CaffeineCacheConfig.USER).get(404L))
                .as("异常不能留下缓存条目").isNull();
    }

    @Test
    @DisplayName("同一 key 的并发未命中只回源一次（sync = true 的单飞）")
    void concurrentMissLoadsOnlyOnce() throws Exception {
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<UserDTO>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return bizDataService.getUserById(1L);
                }));
            }
            start.countDown();
            for (Future<UserDTO> future : futures) {
                assertThat(future.get(10, TimeUnit.SECONDS)).isNotNull();
            }
        } finally {
            pool.shutdownNow();
        }

        // 默认的 sync = false 下这里是 20（实测过）；加了 sync 之后其余线程等第一个线程的结果
        assertThat(userRepository.loadCount())
                .as("%d 个线程同时未命中，只允许一次回源", threads)
                .isEqualTo(1);
    }

    @Test
    @DisplayName("商品走的是另一个缓存空间，同样只回源一次")
    void goodsCacheIsSeparate() {
        bizDataService.getGoodsById(100L);
        bizDataService.getGoodsById(100L);
        assertThatThrownBy(() -> bizDataService.getGoodsById(999L))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> bizDataService.getGoodsById(999L))
                .isInstanceOf(ResourceNotFoundException.class);

        // 100L 第二次命中缓存 → 1 次回源；999L 不存在且不缓存异常 → 2 次回源
        assertThat(goodsRepository.loadCount()).isEqualTo(3);
        assertThat(userRepository.loadCount()).as("商品访问不该打到用户库").isZero();
    }
}