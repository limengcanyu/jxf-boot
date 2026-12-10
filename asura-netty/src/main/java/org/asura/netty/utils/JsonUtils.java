package org.asura.netty.utils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * JSON 工具。
 *
 * <p>原来抛的是裸 {@code RuntimeException}，日志里只写一句 {@code "object to json exception"}，
 * 既没有原始报文也没有根因，出问题时完全查不下去。现在抛 {@link IllegalArgumentException}，
 * 并把报文带进异常消息。
 */
public final class JsonUtils {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private JsonUtils() {
    }

    public static String toJson(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("序列化失败：" + value, e);
        }
    }

    public static <T> T fromJson(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("反序列化失败，期望 " + type.getSimpleName() + "，报文：" + json, e);
        }
    }
}