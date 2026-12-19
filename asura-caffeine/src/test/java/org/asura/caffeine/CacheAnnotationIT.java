package org.asura.caffeine;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.UserDTO;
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

/**
 * 注解式缓存必须经过 Spring 代理才能生效，所以用容器测试验证：
 * {@code @Cacheable} 命中、{@code @CachePut} 覆盖、{@code @CacheEvict} 清除，
 * 以及 {@code unless} 真的拦住了空结果。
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
    @DisplayName("@CacheEvict 删除后再次查询会重新回源，且查到的是 null")
    void cacheEvictForcesReload() {
        assertThat(bizDataService.getUserById(2L)).isNotNull();
        bizDataService.deleteUser(2L);

        assertThat(bizDataService.getUserById(2L)).isNull();
        assertThat(userRepository.loadCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("查不到的 id 不会把 null 缓存起来，每次都回源")
    void nullResultIsNotCached() {
        assertThat(bizDataService.getUserById(404L)).isNull();
        assertThat(bizDataService.getUserById(404L)).isNull();

        // unless = "#result == null" 没生效的话，第二次会命中"空值缓存"，计数停在 1。
        // 后果是数据后来写进来了、接口还在返回 null，只能等过期。
        assertThat(userRepository.loadCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("商品走的是另一个缓存空间，同样只回源一次")
    void goodsCacheIsSeparate() {
        bizDataService.getGoodsById(100L);
        bizDataService.getGoodsById(100L);
        bizDataService.getGoodsById(999L);
        bizDataService.getGoodsById(999L);

        // 100L 第二次命中缓存 → 1 次回源；999L 不存在且不缓存空值 → 2 次回源
        assertThat(goodsRepository.loadCount()).isEqualTo(3);
        assertThat(userRepository.loadCount()).as("商品访问不该打到用户库").isZero();
    }
}