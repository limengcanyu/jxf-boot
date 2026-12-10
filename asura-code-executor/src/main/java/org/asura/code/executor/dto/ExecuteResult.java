package org.asura.code.executor.dto;

/**
 * 一次执行的结果。
 *
 * <p>用 record 而不是可变 POJO：这个对象只在"执行完 → 返回"的路上出现一次，
 * 没有任何调用方需要 setter。
 *
 * @param success      是否成功（编译通过且进程正常退出）
 * @param output       子进程的 stdout + stderr
 * @param compileError 编译失败时的报错，成功时为 null
 * @param elapsedMs    编译 + 运行总耗时
 */
public record ExecuteResult(boolean success, String output, String compileError, long elapsedMs) {

    public static ExecuteResult ok(String output, long elapsedMs) {
        return new ExecuteResult(true, output, null, elapsedMs);
    }

    public static ExecuteResult compileFailed(String compileError, long elapsedMs) {
        return new ExecuteResult(false, null, compileError, elapsedMs);
    }

    public static ExecuteResult failed(String message, long elapsedMs) {
        return new ExecuteResult(false, message, null, elapsedMs);
    }
}