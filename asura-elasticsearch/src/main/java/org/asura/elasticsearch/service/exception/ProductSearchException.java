package org.asura.elasticsearch.service.exception;

/**
 * 搜索/聚合执行失败（ES 不可用、DSL 非法、超时等）。
 *
 * <p>和 {@link ProductNotFoundException} 分开：找不到是业务结果，执行失败是基础设施问题，
 * 前者回 404，后者回 503 并触发告警。</p>
 */
public class ProductSearchException extends RuntimeException {

    public ProductSearchException(String message, Throwable cause) {
        super(message, cause);
    }
}