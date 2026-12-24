package org.asura.caffeine.service;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.GoodsDTO;
import org.asura.caffeine.repository.GoodsRepository;
import org.asura.caffeine.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 显式缓存操作的语义。
 *
 * <p>注解路径（{@code @Cacheable} / {@code @CachePut}）由 {@code CacheAnnotationIT} 在真实容器里验，
 * 这里直接 new 出来的实例没有代理，注解不会生效——所以只测两件不依赖切面的事：
 * 查询拿到的对象是不是真的（别返回 null 让上游 NPE），以及 {@code clearCache} 到底有没有清空。
 */
class BizDataServiceImplTest {

    private SimpleCacheManager cacheManager;
    private GoodsRepository goodsRepository;
    private BizDataServiceImpl service;

    @BeforeEach
    void setUp() {
        cacheManager = new SimpleCacheManager();
        cacheManager.setCaches(List.of(
                new CaffeineCache(CaffeineCacheConfig.USER, Caffeine.newBuilder().build()),
                new CaffeineCache(CaffeineCacheConfig.GOODS, Caffeine.newBuilder().build())));
        cacheManager.afterPropertiesSet();

        goodsRepository = new GoodsRepository();
        service = new BizDataServiceImpl(cacheManager, new UserRepository(), goodsRepository);
    }

    @Test
    @DisplayName("查商品返回真实字段，而不是一个 null 让上游拼接时 NPE")
    void getGoodsByIdReturnsRealFields() {
        GoodsDTO goods = service.getGoodsById(100L);

        assertThat(goods).isNotNull();
        assertThat(goods.getGoodsName()).isEqualTo("机械键盘");
        assertThat(goods.getPrice()).isEqualByComparingTo(new BigDecimal("499.00"));
        assertThat(goods.getStock()).isEqualTo(120);
    }

    @Test
    @DisplayName("clearCache 真的清空缓存空间：写入一条之后必须读不到")
    void clearCacheEmptiesTheNamedCache() {
        var goodsCache = cacheManager.getCache(CaffeineCacheConfig.GOODS);
        goodsCache.put(100L, new GoodsDTO(100L, "机械键盘", new BigDecimal("499.00"), 120));
        assertThat(goodsCache.get(100L, GoodsDTO.class)).isNotNull();

        service.clearCache(CaffeineCacheConfig.GOODS);

        assertThat(goodsCache.get(100L, GoodsDTO.class))
                .as("删掉 cache.clear() 之后这条会残留，接口说「已清空」但数据还在")
                .isNull();
    }
}