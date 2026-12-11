package org.asura.disruptor.dto;

/**
 * 运行状态快照。
 *
 * <p>{@code remainingCapacity} 是调用这一刻的瞬时值，下一次消费就会变，
 * 不能当成"容量"来用——判满只有发布时的 {@code tryPublishEvent} 返回值说了算。
 */
public record DisruptorStatsResponse(long processed,
                                     long failed,
                                     long remainingCapacity,
                                     int bufferSize) {
}