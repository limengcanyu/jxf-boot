package org.asura.cosid.controller.dto;

import java.util.List;

/**
 * 批量取号结果：{@code ids} 与 {@code texts} 下标一一对应。
 *
 * <p>刻意不用 {@code List<IdView>}：批量场景（例如导 1000 行数据要先占 1000 个号）
 * 调用方通常只要一列，平铺成两个数组既省一层嵌套，也省掉重复的字段名。
 */
public record BatchIdView(List<Long> ids, List<String> texts) {
}