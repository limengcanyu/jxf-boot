package org.asura.redisson.demo;

import org.asura.redisson.lock.DistributedLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * 注解式分布式锁的示例业务：同一个订单的支付动作只能串行执行。
 *
 * <p>key 用 SpEL 拼订单号，不同订单互不影响；如果写成固定字符串，
 * 全站支付会被串成一条线——这是注解锁最常见的事故。</p>
 */
@Service
public class DemoOrderService {

    private static final Logger log = LoggerFactory.getLogger(DemoOrderService.class);

    /**
     * 模拟耗时 300ms 的支付动作。注意 {@code @DistributedLock} 用的是方法参数名，
     * Spring Boot 编译默认保留 {@code -parameters}，所以 {@code #orderId} 能取到值。
     */
    @DistributedLock(key = "'demo:pay:' + #orderId", waitTimeSeconds = 2, leaseTimeSeconds = 5)
    public String pay(String orderId) {
        String instance = UUID.randomUUID().toString().substring(0, 4);
        Instant start = Instant.now();
        sleep(Duration.ofMillis(300));
        log.info("订单支付完成 orderId={} instance={} cost={}ms", orderId, instance,
                Duration.between(start, Instant.now()).toMillis());
        return "paid " + orderId + " by " + instance;
    }

    private void sleep(Duration duration) {
        try {
            Thread.sleep(duration.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("支付被中断", e);
        }
    }
}