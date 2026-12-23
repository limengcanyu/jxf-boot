package org.asura.redis.jedis.exception;

/**
 * 缓存未命中。
 *
 * <p>以前控制器直接 {@code ResponseEntity.notFound().build()}：状态码对，但 body 是零字节、
 * 没有 {@code Content-Type}。前端按 ProblemDetail 信封解析拿到空串，只能自己编文案；
 * 带 {@code Accept: application/xml} 时也一样是空的。交给 advice 统一产出 404 信封。
 */
public class CacheMissException extends RuntimeException {

    private final String key;

    public CacheMissException(String key) {
        super("缓存未命中：" + key);
        this.key = key;
    }

    /** 未命中的业务键（不含前缀）。 */
    public String key() {
        return key;
    }
}
