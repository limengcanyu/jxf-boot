package org.asura.async.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * 记录 {@code @Async void} 方法里没被捕获的异常。
 * <p>
 * {@code void} 异步方法的异常既不会返回给调用方，也不会进 future，默认只打一行日志——
 * 线上最常见的现象就是"任务没执行，但没人知道"。生产环境把这里换成告警，
 * 测试里用它断言"异常确实被兜住了"。
 * <p>
 * <b>只保留最近 {@value #MAX_RETAINED} 条，另用计数器记总数</b>：下游全挂时失败会连续刷屏，
 * 一个无界的 list 本身就是内存泄漏——记录器不该比它监视的服务先 OOM。
 * 排查时"最近发生了什么"够用，长期趋势看 {@link #totalFailures()}，别在内存里攒全量。
 */
@Component
public class AsyncFailureRecorder {

    private static final Logger log = LoggerFactory.getLogger(AsyncFailureRecorder.class);

    /** 保留多少条明细。够回看一次故障窗口，又不至于把内存吃满。 */
    static final int MAX_RETAINED = 100;

    private final Deque<String> failures = new ArrayDeque<>();

    private long total;

    public void record(Throwable ex, Method method, Object... params) {
        String failure = method.getName() + " -> " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
        retain(failure);
        log.error("异步任务失败（已记录，请接入告警）：{}", failure, ex);
    }

    private synchronized void retain(String failure) {
        if (failures.size() == MAX_RETAINED) {
            failures.removeFirst();
        }
        failures.addLast(failure);
        total++;
    }

    /** 最近 {@value #MAX_RETAINED} 条失败明细，按发生顺序。 */
    public synchronized List<String> snapshot() {
        return List.copyOf(failures);
    }

    /** 进程启动以来的失败总数（不受保留条数限制）。 */
    public synchronized long totalFailures() {
        return total;
    }

    public synchronized void clear() {
        failures.clear();
        total = 0;
    }
}