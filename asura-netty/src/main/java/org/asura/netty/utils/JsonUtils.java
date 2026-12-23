package org.asura.netty.utils;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * JSON 工具。
 *
 * <p>原来抛的是裸 {@code RuntimeException}，日志里只写一句 {@code "object to json exception"}，
 * 既没有原始报文也没有根因，出问题时完全查不下去。现在抛 {@link IllegalArgumentException}，
 * 并把报文带进异常消息。
 */
public final class JsonUtils {

    /**
     * Jackson 3 的 ObjectMapper 是不可变的，{@code new ObjectMapper()} 不再是不推荐、而是根本构不出来；
     * {@code JsonMapper.shared()} 是官方给的单例，等价于 Jackson 2 时代的 {@code new ObjectMapper()}。
     *
     * <p>别把它改成 {@code new Jackson3Codec()} 那类带 default typing 的 mapper：netty 这条链路
     * 解码的是客户端约定好的 {@code UserMessage}，不是任意类型，塞类型信息反而把报文撑大。
     */
    private static final ObjectMapper MAPPER = JsonMapper.shared();

    private JsonUtils() {
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("序列化失败：" + value, e);
        }
    }

    public static <T> T fromJson(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("反序列化失败，期望 " + type.getSimpleName() + "，报文：" + json, e);
        }
    }
}