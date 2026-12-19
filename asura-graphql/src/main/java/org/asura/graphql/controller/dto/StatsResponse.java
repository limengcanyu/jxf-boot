package org.asura.graphql.controller.dto;

/**
 * 仓储调用计数。
 *
 * <p>这是只读诊断数据，跨层复用同一个 record 比在 service 里再定义一份、再由 api 层抄一遍更划算；
 * 一旦它开始承载业务字段，就该按分层拆开。
 *
 * <p>批量与单条分开计：只统计单条调用时，反方向的 {@code Book.author} 批量加载在指标上完全看不见（
 * 首版就漏了 {@code authorBatchCalls}，实测才发现 {@code books{author{name}}} 的批量调用无处可查）。
 */
public record StatsResponse(int totalBooks, int bookBatchCalls, int bookSingleCalls,
                            int authorBatchCalls, int authorSingleCalls) {
}
