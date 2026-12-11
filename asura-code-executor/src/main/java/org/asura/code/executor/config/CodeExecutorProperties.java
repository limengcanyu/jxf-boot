package org.asura.code.executor.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 代码执行器的边界参数。
 *
 * <p>默认 {@code enabled=false}：这些接口能执行任意 Java 代码，等于把一个远程代码执行入口
 * 挂到 Web 上。默认关掉，只在自己明确知道在干什么的时候打开（dev profile 里已打开）。
 *
 * <p><b>编译超时与运行超时是两个独立预算</b>，不要合成一个。早先两者共用 {@code timeout}，
 * 于是"先把 {@code timeout} 调到 2 秒、再跑一个死循环"的用例在整仓并行构建时会偶发失败：
 * 机器满载时 {@code javac} 冷启动就要 2 秒以上，还没进入执行阶段就被判定成"执行超时"。
 * 编译的是调用方提交的源码，耗时与它的业务逻辑无关，不该占用"这段代码能跑多久"的预算。
 *
 * @param enabled        是否暴露执行接口
 * @param timeout        运行阶段的时长上限（不含编译）
 * @param compileTimeout 编译阶段的时长上限，与运行超时独立
 * @param maxOutputBytes 回传给调用方的输出上限，超出部分截断
 * @param maxSourceBytes 允许提交的源码大小上限
 */
@ConfigurationProperties("asura.code-executor")
public record CodeExecutorProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("10s") Duration timeout,
        @DefaultValue("30s") Duration compileTimeout,
        @DefaultValue("16384") int maxOutputBytes,
        @DefaultValue("65536") int maxSourceBytes) {

    public CodeExecutorProperties {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            timeout = Duration.ofSeconds(10);
        }
        if (compileTimeout == null || compileTimeout.isNegative() || compileTimeout.isZero()) {
            compileTimeout = Duration.ofSeconds(30);
        }
        if (maxOutputBytes <= 0) {
            maxOutputBytes = 16384;
        }
        if (maxSourceBytes <= 0) {
            maxSourceBytes = 65536;
        }
    }
}