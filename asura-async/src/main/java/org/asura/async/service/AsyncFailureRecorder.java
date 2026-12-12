package org.asura.async.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 记录 {@code @Async void} 方法里没被捕获的异常。
 * <p>
 * {@code void} 异步方法的异常既不会返回给调用方，也不会进 future，默认只打一行日志——
 * 线上最常见的现象就是"任务没执行，但没人知道"。生产环境把这里换成告警，
 * 测试里用它断言"异常确实被兜住了"。
 */
@Component
public class AsyncFailureRecorder {

    private static final Logger log = LoggerFactory.getLogger(AsyncFailureRecorder.class);

    private final List<String> failures = new CopyOnWriteArrayList<>();

    public void record(Throwable ex, Method method, Object... params) {
        String failure = method.getName() + " -> " + ex.getClass().getSimpleName() + ": " + ex.getMessage();
        failures.add(failure);
        log.error("异步任务失败（已记录，请接入告警）：{}", failure, ex);
    }

    public List<String> snapshot() {
        return List.copyOf(failures);
    }

    public void clear() {
        failures.clear();
    }
}
