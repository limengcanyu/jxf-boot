package org.asura.caffeine.exception;

/**
 * 查询类接口"目标不存在"。挂在 404 上，带一个稳定的 error 码，让前端能区分
 * "用户不存在"和"商品不存在"，而不是只看到一个空 body。
 *
 * <p>整改前控制器写的是 {@code ResponseEntity.notFound().build()}——状态码对了，
 * 但响应体是空的，和"清空不存在的缓存"那种带结构化错误体的 404 又是两种形状。
 */
public class ResourceNotFoundException extends RuntimeException {

    private final String error;

    public ResourceNotFoundException(String error, String detail) {
        super(detail);
        this.error = error;
    }

    public String getError() {
        return error;
    }
}