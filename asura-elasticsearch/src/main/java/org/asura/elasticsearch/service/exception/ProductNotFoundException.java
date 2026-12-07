package org.asura.elasticsearch.service.exception;

/**
 * 商品在索引里不存在。
 *
 * <p>ES 是“最终一致”的检索副本，找不到不一定是数据没入库——可能是还没 refresh。
 * 所以对外统一按 404 暴露，同时提醒调用方先确认写入侧的状态。</p>
 */
public class ProductNotFoundException extends RuntimeException {

    public ProductNotFoundException(String id) {
        super("索引中没有商品: id=" + id);
    }
}