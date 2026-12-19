package org.asura.arthas.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 演示用的可调参数。
 *
 * <p>{@code latencyMillis} 是刻意的：定价循环里没有真实 IO，不人为放慢的话
 * {@code trace} 和 {@code watch '#cost'} 出来的耗时全是 0，演示不了"哪个环节慢"。
 * 默认 0，业务代码在默认配置下不带任何等待。
 */
@ConfigurationProperties("asura.arthas-demo")
public record DemoProperties(

        @DefaultValue("0") long latencyMillis) {
}
