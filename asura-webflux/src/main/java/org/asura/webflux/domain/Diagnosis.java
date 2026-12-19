package org.asura.webflux.domain;

/**
 * 一次阻塞式检查的结果。
 *
 * @param roomId         机房编号
 * @param threadName     真正执行阻塞调用的线程名
 * @param blockingMillis 阻塞耗时
 * @param onEventLoop    是否不幸落在了 event loop 线程上（正常应为 false）
 */
public record Diagnosis(String roomId, String threadName, long blockingMillis, boolean onEventLoop) {

    public static Diagnosis of(String roomId, String threadName, long blockingMillis) {
        return new Diagnosis(roomId, threadName, blockingMillis, threadName.contains("reactor-http-nio"));
    }
}
