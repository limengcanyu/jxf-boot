package org.asura.liteflow.service;

import org.asura.liteflow.domain.OrderContext;

/**
 * 审计留痕出口。和 {@link NotificationGateway} 一样，它属于"支付成功之后才跑的旁路动作"：
 * 真实实现写审计表、投 MQ、发到日志平台，任何一种都可能失败。
 * <p>
 * 抽成接口是为了让失败可注入——{@code audit} 节点必须自己吞异常（见 {@code AuditComponent}），
 * 这个降级逻辑没有可替换的实现就没法验证。
 */
public interface AuditRecorder {

    /**
     * 记录一条已成单的审计流水。抛异常由调用方决定怎么处理：对 {@code audit} 节点来说，
     * 只记失败、不上抛，因为钱已经收了。
     */
    void record(OrderContext context);
}