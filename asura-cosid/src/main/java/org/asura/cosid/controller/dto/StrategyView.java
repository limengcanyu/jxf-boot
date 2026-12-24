package org.asura.cosid.controller.dto;

import java.util.Map;

/**
 * 一个生成器的静态画像。
 *
 * <p>{@code strategy} 是 {@code snowflake} / {@code segment} 一类策略名，{@code store} 是号段/槽位存在哪，
 * {@code details} 是策略自己的补充信息（epoch、机器号来源、step 等），原样透传不做结构约束——
 * 不同策略的细节字段本来就不一样，硬编成固定字段会让新增策略必须改代码。
 */
public record StrategyView(String name, String strategy, String store, Map<String, Object> details) {
}