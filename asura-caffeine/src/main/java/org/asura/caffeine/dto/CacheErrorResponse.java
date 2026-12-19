package org.asura.caffeine.dto;

/**
 * 错误响应体。只带两个字段：哪类错误、涉及哪个缓存名，不把内部异常栈透出去。
 */
public record CacheErrorResponse(String error, String cache) {
}