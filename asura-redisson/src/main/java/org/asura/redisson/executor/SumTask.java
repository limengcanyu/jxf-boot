package org.asura.redisson.executor;

import java.io.Serializable;
import java.util.concurrent.Callable;

/**
 * 分布式任务：会被序列化后丢进 Redis，由任意一个 registered worker 执行。
 *
 * <p>约束：只放<b>可序列化的入参</b>，不要注入 Spring Bean（需要时用 {@code @RInject} 注入
 * {@code RedissonClient}），也不要依赖本机文件或内存状态。</p>
 */
public class SumTask implements Callable<Long>, Serializable {

    // 反序列化需要无参构造 + setter（Redisson 在另一个实例上还原任务对象）
    private long from;
    private long to;

    public SumTask() {
    }

    public SumTask(long from, long to) {
        this.from = from;
        this.to = to;
    }

    public long getFrom() {
        return from;
    }

    public void setFrom(long from) {
        this.from = from;
    }

    public long getTo() {
        return to;
    }

    public void setTo(long to) {
        this.to = to;
    }

    @Override
    public Long call() throws Exception {
        long sum = 0;
        for (long i = from; i <= to; i++) {
            sum += i;
        }
        // 模拟耗时，便于观察任务在哪个实例上执行
        Thread.sleep(20);
        return sum;
    }
}