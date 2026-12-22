package org.asura.caffeine.service;

import java.util.Objects;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.GoodsDTO;
import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.exception.CacheNotConfiguredException;
import org.asura.caffeine.exception.ResourceNotFoundException;
import org.asura.caffeine.repository.GoodsRepository;
import org.asura.caffeine.repository.UserRepository;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 注解式缓存 + 手动操作缓存两种写法。
 *
 * <p>注解只对经过 Spring 代理的外部调用生效：同类内部方法互调不会走缓存，
 * 这是最常见的"缓存没生效"原因。
 *
 * <p>"查不到"不走"返回 null + unless"：返回 null 要求每个调用方记得判空，漏一处就是空 body + 200；
 * 这里直接抛 404，异常不产生 result，缓存也就不会被写进空值。
 *
 * <p>两个查询都带 {@code sync = true}：默认的 {@code sync = false} 下，同一个 key 的并发未命中
 * 会**每个线程各回源一次**（实测 20 并发 = 20 次回源），而本模块用原生 Caffeine 的
 * {@code cache.get(key, loader)} 演示的单飞正好是相反语义。注解路径加上 {@code sync} 之后，
 * 同一 key 只有一个线程进方法，其余线程等它的结果——两处行为才对得上。
 */
@Service
public class BizDataServiceImpl implements BizDataService {

    private final CacheManager cacheManager;
    private final UserRepository userRepository;
    private final GoodsRepository goodsRepository;

    public BizDataServiceImpl(CacheManager cacheManager,
                              UserRepository userRepository,
                              GoodsRepository goodsRepository) {
        this.cacheManager = cacheManager;
        this.userRepository = userRepository;
        this.goodsRepository = goodsRepository;
    }

    /**
     * 查不到直接抛 404。
     *
     * <p>不用 {@code @Cacheable(unless = "#result == null")} 来兜"查不到"：
     * 返回 null 的写法要求调用方每次都记得判空，漏一处就是空 body + 200；
     * 抛异常则只有一条出口，缓存也不会被写入（异常不产生 result）。
     */
    @Override
    @Cacheable(value = CaffeineCacheConfig.USER, key = "#userId", sync = true)
    public UserDTO getUserById(Long userId) {
        UserDTO user = userRepository.findById(userId);
        if (user == null) {
            throw new ResourceNotFoundException("user-not-found", "用户不存在：" + userId);
        }
        return user;
    }

    @Override
    @CachePut(value = CaffeineCacheConfig.USER, key = "#user.userId")
    public UserDTO updateUser(UserDTO user) {
        return userRepository.save(user);
    }

    @Override
    @CacheEvict(value = CaffeineCacheConfig.USER, key = "#userId")
    public void deleteUser(Long userId) {
        userRepository.delete(userId);
    }

    @Override
    @Cacheable(value = CaffeineCacheConfig.GOODS, key = "#goodsId", sync = true)
    public GoodsDTO getGoodsById(Long goodsId) {
        GoodsDTO goods = goodsRepository.findById(goodsId);
        if (goods == null) {
            throw new ResourceNotFoundException("goods-not-found", "商品不存在：" + goodsId);
        }
        return goods;
    }

    /**
     * 手动写缓存。key 用路径上的 {@code userId}，value 里也带 {@code userId}，
     * 两者不一致时必须拒掉：否则缓存里会出现"key=1、value.userId=999"这种条目，
     * 之后所有读 1 的调用都会拿到别人的数据，而且从缓存里看不出是谁写错了。
     */
    @Override
    public void putManualCache(Long userId, UserDTO user) {
        if (!Objects.equals(user.getUserId(), userId)) {
            throw new IllegalArgumentException(
                    "路径 userId=" + userId + " 与请求体 userId=" + user.getUserId() + " 不一致");
        }
        cache(CaffeineCacheConfig.USER).put(userId, user);
    }

    @Override
    public UserDTO getManualCache(Long userId) {
        UserDTO cached = cache(CaffeineCacheConfig.USER).get(userId, UserDTO.class);
        if (cached == null) {
            throw new ResourceNotFoundException("cache-entry-not-found", "缓存未命中：userId=" + userId);
        }
        return cached;
    }

    @Override
    public void evictManualCache(Long userId) {
        cache(CaffeineCacheConfig.USER).evict(userId);
    }

    @Override
    public void clearCache(String cacheName) {
        cache(cacheName).clear();
    }

    /** 缓存没配置就抛领域异常，由 GlobalExceptionHandler 转成 404，不要拿 null 继续往下走 */
    private Cache cache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache == null) {
            throw new CacheNotConfiguredException(name);
        }
        return cache;
    }
}