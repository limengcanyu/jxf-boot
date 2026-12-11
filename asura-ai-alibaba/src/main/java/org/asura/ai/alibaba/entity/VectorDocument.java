package org.asura.ai.alibaba.entity;

import java.util.List;
import java.util.Map;

/**
 * 向量文档。
 *
 * <p>原先是 {@code RedisVectorStoreServiceImpl} 的静态内部类，接口反过来 import 实现类，
 * 这是把实现细节塞进了方法签名。挪到 entity 之后，接口只依赖领域对象。
 *
 * @param id       文档 ID，为空时由存储层生成
 * @param content  原文
 * @param vector   L2 归一化后的向量，与 {@code content} 一起落盘，检索时直接比，不用重算
 * @param metadata 附加信息，可为空
 */
public record VectorDocument(String id, String content, List<Double> vector, Map<String, Object> metadata) {

    /** 构建待写入的文档：ID 缺失时生成，向量按内容现算。 */
    public static VectorDocument of(String id, String content, List<Double> vector) {
        return new VectorDocument(id, content, vector, Map.of());
    }
}