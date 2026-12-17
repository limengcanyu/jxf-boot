package org.asura.redisson.remote;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.asura.redisson.interfaces.HelloService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RRemoteService;
import org.redisson.api.RedissonClient;

/**
 * 注册动作由 {@code @PostConstruct} 触发，不连 Redis 也能验证。
 */
class RemoteServiceRegistrarTest {

    @Test
    @DisplayName("register 把实现按接口类型注册到远程服务上")
    void registersImplementationUnderInterfaceType() {
        RedissonClient client = mock(RedissonClient.class);
        RRemoteService remoteService = mock(RRemoteService.class);
        HelloService implementation = mock(HelloService.class);
        when(client.getRemoteService()).thenReturn(remoteService);

        new RemoteServiceRegistrar(client, implementation).register();

        verify(remoteService).register(HelloService.class, implementation);
    }

    @Test
    @DisplayName("shutdown 反注册本实例，不然滚动发布后请求还会打给已经关掉的实例")
    void deregistersOnShutdown() {
        RedissonClient client = mock(RedissonClient.class);
        RRemoteService remoteService = mock(RRemoteService.class);
        HelloService implementation = mock(HelloService.class);
        when(client.getRemoteService()).thenReturn(remoteService);

        new RemoteServiceRegistrar(client, implementation).shutdown();

        verify(remoteService).deregister(HelloService.class);
    }

    @Test
    @DisplayName("Redis 已不可用时反注册只记日志，不能让关闭流程抛异常")
    void shutdownSwallowsRedisFailure() {
        RedissonClient client = mock(RedissonClient.class);
        RRemoteService remoteService = mock(RRemoteService.class);
        HelloService implementation = mock(HelloService.class);
        when(client.getRemoteService()).thenReturn(remoteService);
        doThrow(new IllegalStateException("redis down")).when(remoteService).deregister(HelloService.class);

        RemoteServiceRegistrar registrar = new RemoteServiceRegistrar(client, implementation);

        assertThatCode(registrar::shutdown).doesNotThrowAnyException();
    }
}