package org.asura.cosid.controller.dto;

/**
 * 一个号的两个视图：{@code id} 给程序用，{@code text} 给人读/给前端直接展示。
 *
 * <p>两者由同一个号编码而来（见 {@code IdGeneratorService}），不是两次取号。
 * {@code id} 用 {@code long} 而不是 {@code String}：雪花号 19 位，放进 JS 的 {@code number}
 * 会超过 2^53 丢精度——前端要参与计算时必须转字符串，这一点在 README 里写明。
 */
public record IdView(long id, String text) {
}