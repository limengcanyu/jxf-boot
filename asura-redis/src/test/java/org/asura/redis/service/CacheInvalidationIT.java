package org.asura.redis.service;

import org.asura.redis.repository.OrderRepository;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 缓存失效广播：发布后本实例（等同于"其它实例"）的缓存应被清掉，下一次读回到数据库。
 *
 * <p>Pub/Sub 是异步的，所以这里用轮询等待而不是 sleep 固定时长。</p>
 */
@SpringBootTest
class CacheInvalidationIT extends AbstractRedisIntegrationTest {

    @Autowired
    private CacheInvalidationPublisher publisher;

    @Autowired
    private OrderQueryService orderQueryService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CacheManager cacheManager;

    @Test
    @DisplayName("收到广播后清掉对应的缓存条目")
    void shouldEvictAfterBroadcast() throws Exception {
        cacheManager.getCache("order").clear();
        orderRepository.resetLoadCount();
        orderQueryService.get("O-1003");
        assertThat(cacheManager.getCache("order").get("O-1003")).isNotNull();

        publisher.publish("order", "O-1003");

        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline && cacheManager.getCache("order").get("O-1003") != null) {
            Thread.sleep(50);
        }

        assertThat(cacheManager.getCache("order").get("O-1003")).isNull();
        orderQueryService.get("O-1003");
        assertThat(orderRepository.loadCount()).isEqualTo(2);
    }
}