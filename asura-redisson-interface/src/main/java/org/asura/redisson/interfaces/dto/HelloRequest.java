package org.asura.redisson.interfaces.dto;

/**
 * 远程调用入参。
 *
 * <p>用 record 而不是 {@code Map<String, Object>}：远程调用的参数要跨进程走 Redis、经 JSON 编解码，
 * 参数名写错在编译期根本无法发现——客户端发出去、服务端拿到 null、返回值看着"正常但不对"，
 * 中间没有栈、没有日志，只有一条 Redis 命令。类型化之后，改参数名会让两端一起编译失败。</p>
 *
 * @param name   称呼，不能为空白，最长 {@value #MAX_NAME_LENGTH} 个字符，不能含控制字符
 * @param repeat 重复次数，1~10；超过上限直接拒绝，避免一句请求把服务端 CPU 打满
 */
public record HelloRequest(String name, int repeat) {

    /**
     * 称呼的长度上限。
     *
     * <p>{@code repeat} 有上限是为了防"一次请求打满 CPU"，{@code name} 的上限防的是另一头：
     * 整个 DTO 要走 Redis 请求队列并原样回显到 {@code HelloReply.text} 里，
     * 一个 1MB 的 name 配上 {@code repeat=10} 就是 10MB 响应——校验只防一半等于没防。</p>
     */
    public static final int MAX_NAME_LENGTH = 64;

    public HelloRequest {
        // 先 strip 再量长度：否则 " 64 个字 + 首尾空格" 会被误判超长
        name = name == null ? null : name.strip();
        if (name == null || name.isEmpty()) {
            throw new IllegalArgumentException("name 不能为空白");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("name 长度不能超过 " + MAX_NAME_LENGTH + "，实际 " + name.length());
        }
        for (int i = 0; i < name.length(); i++) {
            if (Character.isISOControl(name.charAt(i))) {
                // 换行会让服务端日志一行变两行（日志伪造），NUL 更会直接截断下游的 C 实现
                throw new IllegalArgumentException("name 不能包含控制字符（换行、制表符等），位置 " + i);
            }
        }
        if (repeat < 1 || repeat > 10) {
            throw new IllegalArgumentException("repeat 必须在 1~10 之间，实际 " + repeat);
        }
    }

    /** 最常用的一种：只传称呼，重复一次。 */
    public static HelloRequest of(String name) {
        return new HelloRequest(name, 1);
    }
}
