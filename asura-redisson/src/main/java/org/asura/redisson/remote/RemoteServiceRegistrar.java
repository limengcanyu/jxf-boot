package org.asura.redisson.remote;

import org.asura.redisson.interfaces.HelloService;
import jakarta.annotation.PostConstruct;
import org.redisson.api.RRemoteService;
import org.redisson.api.RedissonClient;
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
}