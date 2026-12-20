package org.asura.mongodb.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/**
 * 商品不存在（{@code GET /{id}} 查不到、库存转移的源或目标不存在）。
 *
 * <p>原来它是 {@code ProductService} 的嵌套类，而库存转移用的是 {@code IllegalStateException}——
 * 同一个"这个商品根本不存在"的事实，查询路径回 404、转移路径回 500。
 */
@ResponseStatus(HttpStatus.NOT_FOUND)
public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(String id) {
        super("商品不存在: " + id);
    }

    public ProductNotFoundException(String id, String role) {
        super(role + "不存在: " + id);
    }
}
