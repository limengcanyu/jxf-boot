package org.asura.redis.service;

import org.asura.redis.repository.OrderRepository;
import org.asura.redis.service.exception.OrderNotFoundException;
import org.asura.redis.domain.Order;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

/**
 * 注解式缓存示例：{@code @Cacheable} 走 {@code RedisCacheManager}，TTL 由
 * {@code asura.redis.caches.order} 决定（默认 10 分钟，见 application.yml）。
 *
 * <p>注意两个容易踩的点：</p>
 * <ol>
 *   <li>同类内部调用 {@code this.get(id)} 不经过代理，缓存不生效；</li>
 *   <li>方法抛异常时不会写缓存，所以"查不到"要么返回空对象、要么自己用
 *       {@link CacheAsideService} 处理空值标记。</li>
 * </ol>
 */
@Service
public class OrderQueryService {

    private final OrderRepository orderRepository;

    public OrderQueryService(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    @Cacheable(cacheNames = "order", key = "#id")
    public Order get(String id) {
        return orderRepository.findById(id)
                .orElseThrow(() -> new OrderNotFoundException(id));
    }

    /** 订单变更后主动失效，避免读到旧值。 */
    @CacheEvict(cacheNames = "order", key = "#id")
    public void evict(String id) {
        // 只做缓存失效，数据变更走别的服务
    }
}