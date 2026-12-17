package org.asura.redisson.executor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RScheduledExecutorService;
import org.redisson.api.RedissonClient;
import org.redisson.api.WorkerOptions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

/**
 * worker 注册与注销。
 *
 * <p>这是生命周期组件，测的是"注册时把配置传下去"和"关闭时无论 Redis 是否还活着都不能抛"。
 * 后一条很关键：优雅停机如果在这抛异常，Spring 上下文会带异常退出，进程退出码非 0。
 */
class TaskWorkerRegistrarTest {

    private final RedissonClient redissonClient = mock(RedissonClient.class);
    private final RScheduledExecutorService executor =
            mock(RScheduledExecutorService.class, withSettings().defaultAnswer(org.mockito.Answers.RETURNS_DEFAULTS));

    @Test
    @DisplayName("register 用 workerCount 建池并注册到固定名字的 executor")
    void registerCreatesPoolAndRegisters() {
        when(redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)).thenReturn(executor);
        TaskWorkerRegistrar registrar = new TaskWorkerRegistrar(redissonClient, 3);

        registrar.register();

        verify(executor).registerWorkers(any(WorkerOptions.class));
        registrar.shutdown();
    }

    @Test
    @DisplayName("worker 数量小于 1 在构造期就拒，报错要指向配置项而不是 nThreads <= 0")
    void rejectsNonPositiveWorkerCount() {
        assertThatThrownBy(() -> new TaskWorkerRegistrar(redissonClient, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.task.workers");
        assertThatThrownBy(() -> new TaskWorkerRegistrar(redissonClient, -2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("asura.task.workers");
    }

    @Test
    @DisplayName("shutdown 先注销 worker，再关线程池；池是守护线程不会拖住 JVM")
    void shutdownDeregisters() {
        when(redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)).thenReturn(executor);
        TaskWorkerRegistrar registrar = new TaskWorkerRegistrar(redissonClient, 1);
        registrar.register();

        assertThatCode(registrar::shutdown).doesNotThrowAnyException();
        verify(executor).deregisterWorkers();
    }

    @Test
    @DisplayName("Redis 已不可用时注销失败只记日志，不向上抛")
    void shutdownSwallowsRedisFailure() {
        when(redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)).thenReturn(executor);
        org.mockito.Mockito.doThrow(new IllegalStateException("connection refused"))
                .when(executor).deregisterWorkers();
        TaskWorkerRegistrar registrar = new TaskWorkerRegistrar(redissonClient, 1);
        registrar.register();

        assertThatCode(registrar::shutdown).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("没 register 过就 shutdown 也不 NPE")
    void shutdownWithoutRegister() {
        when(redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)).thenReturn(executor);
        TaskWorkerRegistrar registrar = new TaskWorkerRegistrar(redissonClient, 2);

        assertThatCode(registrar::shutdown).doesNotThrowAnyException();
        verify(executor).deregisterWorkers();
    }

    @Test
    @DisplayName("worker 线程是守护线程且带序号：非守护线程会把 JVM 拖住不退出")
    void workerThreadsAreDaemonAndNumbered() throws Exception {
        TaskWorkerRegistrar registrar = new TaskWorkerRegistrar(redissonClient, 1);
        java.lang.reflect.Method method = TaskWorkerRegistrar.class.getDeclaredMethod("daemonThreadFactory");
        method.setAccessible(true);
        java.util.concurrent.ThreadFactory factory =
                (java.util.concurrent.ThreadFactory) method.invoke(registrar);

        Thread first = factory.newThread(() -> { });
        Thread second = factory.newThread(() -> { });

        assertThat(first.isDaemon()).isTrue();
        assertThat(first.getName()).isEqualTo("asura-task-worker-1");
        assertThat(second.getName()).isEqualTo("asura-task-worker-2");
    }

    @Test
    @DisplayName("executor 名字是跨实例约定的常量，不能随手改")
    void executorNameIsContract() {
        assertThat(TaskWorkerRegistrar.EXECUTOR_NAME).isEqualTo("asura:executor");
    }
}