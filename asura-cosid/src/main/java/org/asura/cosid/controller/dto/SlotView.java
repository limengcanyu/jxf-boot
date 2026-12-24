package org.asura.cosid.controller.dto;

/**
 * 当前实例持有的机器号租约。
 *
 * <p>字段全部来自 {@code cosid_slot} 表的一行：{@code slot} 是机器号（同一个 namespace 内唯一），
 * {@code remainingSeconds} 是租约剩余秒数（归零前后台会续，归零后必须重新申领，申领到的
 * {@code slot} 可能不同），{@code floor}/{@code ceiling} 是这一段租约允许发号的闭区间——
 * 超出区间要换槽，这正是"单个实例在同一毫秒内狂发也不会撞号"的边界。
 *
 * <p>{@code owner} 用 {@code String}：cosid 里它是 {@code Owner} 值对象，序列化后是
 * {@code host:pid} 一类的标识，前端只用来判断"是不是我这台"。
 */
public record SlotView(
        String namespace,
        int slot,
        long fence,
        String owner,
        long expiresAt,
        long remainingSeconds,
        long floor,
        long ceiling) {
}