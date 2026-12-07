package org.asura.elasticsearch.web.exception;

import org.asura.elasticsearch.service.exception.ProductNotFoundException;
import org.asura.elasticsearch.service.exception.ProductSearchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * RFC 9457（ProblemDetail）统一异常响应。
 *
 * <p>区分三类：找不到 → 404，参数自相矛盾 → 400，ES 执行失败 → 503。
 * 不要把 ES 的原始异常信息透给调用方：里面可能带集群地址、索引结构。</p>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ProductNotFoundException.class)
    public ProblemDetail handleNotFound(ProductNotFoundException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
        problem.setTitle("商品不存在");
        return problem;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail handleBadRequest(IllegalArgumentException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
        problem.setTitle("搜索条件非法");
        return problem;
    }

    @ExceptionHandler(ProductSearchException.class)
    public ProblemDetail handleSearchFailure(ProductSearchException e) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.SERVICE_UNAVAILABLE, "搜索服务暂时不可用，请稍后重试");
        problem.setTitle("搜索失败");
        return problem;
    }
}