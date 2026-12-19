package org.asura.redisson.remote;

import org.asura.redisson.interfaces.HelloService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.redisson.api.RRemoteService;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 把本地 {@link HelloService} 实现注册成 Redis 远程服务。
 *
 * <p>远程服务 = 调用方通过 Redis 发请求，由注册了该接口的实例执行。
 * 适合"跨实例调用少数几个内部方法"，不适合替代 HTTP/RPC（没有超时重试、没有负载均衡策略、
 * 消息在 Redis 里排队，Redis 挂了就全断）。</p>
 */
@Component
public class RemoteServiceRegistrar {

    private static final Logger log = LoggerFactory.getLogger(RemoteServiceRegistrar.class);

    private final RedissonClient redissonClient;
    private final HelloService helloService;

    public RemoteServiceRegistrar(RedissonClient redissonClient, HelloService helloService) {
        this.redissonClient = redissonClient;
        this.helloService = helloService;
    }

    @PostConstruct
    void register() {
        RRemoteService remoteService = redissonClient.getRemoteService();
        remoteService.register(HelloService.class, helloService);
    }

    /**
     * 下线时反注册。
     *
     * <p>少了这一步，Redis 里会留着本实例的服务记录：滚动发布后调用方仍然会把请求投给
     * 已经关掉的实例，表现为"偶发超时"，而日志里两边都看不出问题。
     * 与 {@code TaskWorkerRegistrar} 的处理保持一致：Redis 不可用时只记日志，别让关闭流程卡住。</p>
     */
    @PreDestroy
    void shutdown() {
        try {
            redissonClient.getRemoteService().deregister(HelloService.class);
        } catch (RuntimeException e) {
            log.warn("反注册远程服务失败（可能 Redis 已不可用）: {}", e.getMessage());
        }
    }
}