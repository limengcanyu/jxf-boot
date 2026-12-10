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
 * @param enabled        是否暴露执行接口
 * @param timeout        单个任务从编译到运行结束的总时长上限
 * @param maxOutputBytes 回传给调用方的输出上限，超出部分截断
 * @param maxSourceBytes 允许提交的源码大小上限
 */
@ConfigurationProperties("asura.code-executor")
public record CodeExecutorProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("10s") Duration timeout,
        @DefaultValue("16384") int maxOutputBytes,
        @DefaultValue("65536") int maxSourceBytes) {

    public CodeExecutorProperties {
        if (timeout == null || timeout.isNegative() || timeout.isZero()) {
            timeout = Duration.ofSeconds(10);
        }
        if (maxOutputBytes <= 0) {
            maxOutputBytes = 16384;
        }
        if (maxSourceBytes <= 0) {
            maxSourceBytes = 65536;
        }
    }
}