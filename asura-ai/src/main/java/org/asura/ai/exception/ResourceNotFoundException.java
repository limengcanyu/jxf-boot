package org.asura.ai.exception;

/**
 * 按 id 取资源但库里没有（文档、分类、用户）。
 *
 * <p>早先控制器直接 {@code ResponseEntity.notFound().build()}：响应**没有 body、也没有 Content-Type**，
 * 前端拦截器拿不到 {@code {error,status}} 这套信封，只能按裸状态码兜底猜文案。
 * 统一抛这个异常，由 {@link GlobalExceptionHandler} 产出和其它错误同形状的 404。
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
