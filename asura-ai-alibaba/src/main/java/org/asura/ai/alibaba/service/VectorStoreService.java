package org.asura.ai.alibaba.service;

import java.util.List;

import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.entity.VectorMatch;

/**
 * 向量文档存储与检索。
 *
 * <p>接口名不再带 {@code Redis}：实现可以在 Redis 不可用时降级到内存，
 * 名字里写死一个具体中间件会让人误以为没有它就跑不了。
 */
public interface VectorStoreService {

    /**
     * 批量写入。{@code vector} 为空时按内容现算。
     *
     * @param namespace 命名空间
     * @param documents 文档列表
     */
    void addDocuments(String namespace, List<VectorDocument> documents);

    /**
     * 按余弦相似度检索。
     *
     * @param namespace 命名空间
     * @param query     查询文本
     * @param topK      最多返回条数，非正数返回空列表
     * @return 按相似度降序的命中
     */
    List<VectorMatch> search(String namespace, String query, int topK);

    /**
     * 删除指定文档。
     *
     * @param namespace 命名空间
     * @param ids       文档 ID
     * @return 实际删除条数
     */
    int deleteDocuments(String namespace, List<String> ids);

    /**
     * 清空命名空间。
     *
     * @param namespace 命名空间
     * @return 清除条数
     */
    int clear(String namespace);

    /**
     * @return 当前存储介质：{@code REDIS} 或 {@code MEMORY}
     */
    String storageType();
}
