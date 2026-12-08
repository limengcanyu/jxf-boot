package org.asura.async.service;

import org.asura.async.config.AsyncExecutorConfig;
import org.asura.async.support.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

/**
 * 审计留痕：{@code @Async void} 的典型场景——调用方不关心结果，也不该被它拖慢。
 * <p>
 * 代价是异常没人接：这里故意让 orderNo 以 {@code FAIL} 结尾的请求抛错，
 * 演示 {@code AsyncUncaughtExceptionHandler} 如何把"静默失败"变成可观测事件。
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    @Async(AsyncExecutorConfig.EXECUTOR_BEAN)
    public void recordAccess(String orderNo, String reason, String operator) {
        log.info("异步审计 orderNo={} reason={} operator={} tenant={} thread={}",
                orderNo, reason, operator, TenantContext.get(), Thread.currentThread().getName());
        if (orderNo.endsWith("FAIL")) {
            throw new IllegalStateException("审计落库失败（模拟）：" + orderNo);
        }
    }
}