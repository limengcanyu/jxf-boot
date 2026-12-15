package org.asura.redisson.interfaces.dto;

import java.time.Instant;

/**
 * 远程调用返回值。
 *
 * @param text     打招呼的文本
 * @param servedBy 真正执行这次调用的实例标识——多实例部署时用它确认"请求被谁接走了"
 * @param servedAt 服务端的执行时刻
 *
 * <p>{@link Instant} 这类时间类型是远程调用的经典坑：Redisson 默认的 {@code JsonJacksonCodec}
 * 内部是裸的 ObjectMapper，没装 JavaTimeModule，<b>序列化这一步就直接抛</b>
 * {@code InvalidDefinitionException}（更早的 Jackson 版本是写成一串浮点秒数，等反序列化时才失败）。
 * 用它的服务端必须自己给 codec 装模块，见 {@code asura-redisson} 的 {@code RedissonConfig}。</p>
 */
public record HelloReply(String text, String servedBy, Instant servedAt) {
}
