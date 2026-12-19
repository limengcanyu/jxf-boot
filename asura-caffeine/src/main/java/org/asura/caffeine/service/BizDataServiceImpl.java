package org.asura.caffeine.service;

import org.asura.caffeine.config.CaffeineCacheConfig;
import org.asura.caffeine.dto.GoodsDTO;
import org.asura.caffeine.dto.UserDTO;
import org.asura.caffeine.exception.CacheNotConfiguredException;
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
 * <p>所有查询方法都以 {@code null} 表示"查不到"，配合 {@code unless = "#result == null"}
 * 让空结果不进缓存——否则一次查不到会把这个 key 缓存成空值，等数据写进来之后还在读空。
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

    @Override
    @Cacheable(value = CaffeineCacheConfig.USER, key = "#userId", unless = "#result == null")
    public UserDTO getUserById(Long userId) {
        return userRepository.findById(userId);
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
    @Cacheable(value = CaffeineCacheConfig.GOODS, key = "#goodsId", unless = "#result == null")
    public GoodsDTO getGoodsById(Long goodsId) {
        return goodsRepository.findById(goodsId);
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

    /** 缓存没配置就抛领域异常，由 GlobalExceptionHandler 转成 404，不要拿 null 继续往下走 */
    private Cache cache(String name) {
        Cache cache = cacheManager.getCache(name);
        if (cache == null) {
            throw new CacheNotConfiguredException(name);
        }
        return cache;
    }
}