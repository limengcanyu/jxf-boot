package org.asura.async.support;

import com.alibaba.ttl.TtlRunnable;
import org.springframework.core.task.TaskDecorator;

/**
 * 把提交任务那一刻的租户上下文带进工作线程。
 * <p>
 * 只用 {@code TransmittableThreadLocal} 是不够的：线程池线程复用，任务跑到哪个线程、那个线程
 * 之前留了什么值都不确定。{@code TtlRunnable.get(...)} 在<b>提交时</b>抓快照、<b>执行前后</b>自动
 * 还原/清理，才是线程池场景的正确用法。
 * <p>
 * 注意：{@code TaskDecorator} 只对走这个线程池的任务生效。手动 {@code new Thread()}、
 * 或其它没有装饰器的池，都拿不到上下文。
 */
public class TenantTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable runnable) {
        return TtlRunnable.get(runnable);
    }
}
