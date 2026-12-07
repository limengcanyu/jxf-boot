package org.asura.caffeine.service;

import lombok.extern.slf4j.Slf4j;
import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.GoodsDTO;
import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.repository.UserRepository;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * 注解式缓存 + 手动操作缓存两种写法。
 *
 * 注解只对经过 Spring 代理的外部调用生效：同类内部方法互调不会走缓存，这是最常见的"缓存没生效"原因。
 */
@Slf4j
@Service
public class BizDataServiceImpl implements BizDataService {

    private final CacheManager cacheManager;
    private final UserRepository userRepository;

    public BizDataServiceImpl(CacheManager cacheManager, UserRepository userRepository) {
        this.cacheManager = cacheManager;
        this.userRepository = userRepository;
    }

    @Override
    @Cacheable(value = CaffeineCacheConfig.USER, key = "#userId", unless = "#result == null")
    public UserDTO getUserById(Long userId) {
        log.debug("用户缓存未命中，回源 userId={}", userId);
        return userRepository.findById(userId);
    }

    @Override
    @CachePut(value = CaffeineCacheConfig.USER, key = "#user.userId")
    public UserDTO updateUser(UserDTO user) {
        log.debug("更新用户并写缓存 userId={}", user.getUserId());
        return userRepository.save(user);
    }

    @Override
    @CacheEvict(value = CaffeineCacheConfig.USER, key = "#userId")
    public void deleteUser(Long userId) {
        log.debug("删除用户并清缓存 userId={}", userId);
        userRepository.delete(userId);
    }

    @Override
    @Cacheable(value = CaffeineCacheConfig.GOODS, key = "#goodsId", unless = "#result == null")
    public GoodsDTO getGoodsById(Long goodsId) {
        log.debug("商品缓存未命中，回源 goodsId={}", goodsId);
        return new GoodsDTO(goodsId, "商品_" + goodsId, new BigDecimal("999.00"), 1000);
    }

    @Override
    public void putManualCache(Long userId, UserDTO user) {
        cache(CaffeineCacheConfig.USER).put(userId, user);
    }

    @Override
    public UserDTO getManualCache(Long userId) {
        return cache(CaffeineCacheConfig.USER).get(userId, UserDTO.class);
    }

    @Override
    public void evictManualCache(Long userId) {
        cache(CaffeineCacheConfig.USER).evict(userId);
    }

    @Override
    public void clearCache(String cacheName) {
        cache(cacheName).clear();
    }

    /** 缓存没配置就立刻报错，不要拿 null 继续往下走 */
    private Cache cache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache == null) {
            throw new IllegalStateException("未配置的缓存空间：" + name);
        }
        return cache;
    }
}
