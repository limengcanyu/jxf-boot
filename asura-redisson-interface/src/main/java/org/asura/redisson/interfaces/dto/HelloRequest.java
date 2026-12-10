package org.asura.redisson.interfaces.dto;

/**
 * 远程调用入参。
 *
 * <p>用 record 而不是 {@code Map<String, Object>}：远程调用的参数要跨进程走 Redis、经 JSON 编解码，
 * 参数名写错在编译期根本无法发现——客户端发出去、服务端拿到 null、返回值看着"正常但不对"，
 * 中间没有栈、没有日志，只有一条 Redis 命令。类型化之后，改参数名会让两端一起编译失败。</p>
 *
 * @param name   称呼，不能为空白
 * @param repeat 重复次数，1~10；超过上限直接拒绝，避免一句请求把服务端 CPU 打满
 */
public record HelloRequest(String name, int repeat) {

    public HelloRequest {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name 不能为空白");
        }
        if (repeat < 1 || repeat > 10) {
            throw new IllegalArgumentException("repeat 必须在 1~10 之间，实际 " + repeat);
        }
        name = name.strip();
    }

    /** 最常用的一种：只传称呼，重复一次。 */
    public static HelloRequest of(String name) {
        return new HelloRequest(name, 1);
    }
}
