package org.asura.mongodb.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * 库存不足。
 *
 * <p>语义上是"当前状态不允许这次操作"，按 HTTP 应该是 <b>409 Conflict</b>，不是 500：
 * 请求本身没写错，重发一次也还是不够，得先补货或改数量。原来抛 {@code IllegalStateException}，
 * 统一落到 500「系统内部错误」，调用方会当成服务端故障去重试。
 */
@ResponseStatus(HttpStatus.CONFLICT)
public class InsufficientStockException extends RuntimeException {

    public InsufficientStockException(String productId, int available, int required) {
        super("库存不足: 商品 " + productId + " 可用 " + available + "，需要 " + required);
    }
}
