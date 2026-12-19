package org.asura.caffeine.exception;

/**
 * 请求了一个没在 {@code caffeine.cache.configs} 里声明的缓存空间。
 *
 * <p>整改前 {@code BizDataServiceImpl#cache()} 抛的是 {@link IllegalStateException}，
 * 打到一个不存在的缓存名就走全局兜底变成 500——调用方传错参数，却看起来像服务端崩了。
 * 这类"入参有问题"的分支应该是 404（缓存空间不存在），不是 500。
 */
public class CacheNotConfiguredException extends RuntimeException {

    private final String cacheName;

    public CacheNotConfiguredException(String cacheName) {
        super("未配置的缓存空间：" + cacheName);
        this.cacheName = cacheName;
    }

    public String getCacheName() {
        return cacheName;
    }
}