package org.asura.redisson.executor;

import org.redisson.api.RExecutorFuture;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 提交分布式任务并等待结果。
 *
 * <p>真实业务里通常"提交后返回 taskId，结果另查"；这里为了演示放一个同步等待的入口，
 * 但等待必须有上限——没有超时的 {@code future.get()} 会把 Tomcat 线程吊死。</p>
 */
@Service
public class DistributedTaskService {

    private final RedissonClient redissonClient;

    public DistributedTaskService(RedissonClient redissonClient) {
        this.redissonClient = redissonClient;
    }

    public TaskResult submitSum(long from, long to, Duration timeout) {
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            // 没有上限的等待会把 Tomcat 线程吊死，而 null 进来只会得到一个 NPE
            throw new IllegalArgumentException("timeout 必须是正数");
        }
        RExecutorFuture<Long> future = redissonClient.getExecutorService(TaskWorkerRegistrar.EXECUTOR_NAME)
                .submit(new SumTask(from, to));
        try {
            Long result = future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            return new TaskResult(future.getTaskId(), true, result, null);
        } catch (TimeoutException e) {
            return new TaskResult(future.getTaskId(), false, null, "等待任务结果超时");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new TaskResult(future.getTaskId(), false, null, "等待被中断");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            // 远程任务抛的异常经常没有 message（NPE、AssertionError 之类）：
            // 直接透出去就是 {done:false, error:null}，调用方分不清"成功"还是"失败但没话说"
            String message = cause.getMessage();
            return new TaskResult(future.getTaskId(), false, null,
                    message == null || message.isBlank() ? cause.getClass().getSimpleName() : message);
        }
    }

    public record TaskResult(String taskId, boolean done, Long result, String error) {
    }
}