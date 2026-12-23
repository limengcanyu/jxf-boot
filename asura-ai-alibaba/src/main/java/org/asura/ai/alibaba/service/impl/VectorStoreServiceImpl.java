package org.asura.ai.alibaba.service.impl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import lombok.extern.slf4j.Slf4j;
import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.VectorStoreService;
import org.asura.ai.alibaba.util.CosineSimilarity;
import org.asura.ai.alibaba.service.ResilientStore;
import org.asura.ai.alibaba.service.TextVectorizer;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * 向量存储实现。
 *
 * <p>原实现有三个硬伤：
 * <ol>
 *   <li>文档根本没有向量，{@code VEC_PREFIX} 从来没写过；</li>
 *   <li>{@code search} 把 {@code query} 参数拿去打了条日志就扔掉，取集合的前 K 个返回，
 *       所以换任何查询词结果都一样；</li>
 *   <li>向量是 {@code Math.random()} 生成的，即使真算了相似度也没有意义。</li>
 * </ol>
 *
 * <p>现在：写入时把 {@link TextVectorizer} 算出的向量一起落盘，检索时对每条文档算余弦相似度、
 * 降序取前 K，分数一并返回。{@code namespace} 也真正进了 key 前缀。
 */
@Slf4j
@Service
public class VectorStoreServiceImpl implements VectorStoreService {

    private static final String DOC_KEY = "asura:vector:%s:doc:";
    private static final String IDS_KEY = "asura:vector:%s:ids";
    private static final double MIN_SCORE = 0.0;

    private final ResilientStore store;
    private final ObjectMapper objectMapper;
    private final int dimension;

    public VectorStoreServiceImpl(ResilientStore store, ObjectMapper objectMapper, AiProperties properties) {
        this.store = store;
        this.objectMapper = objectMapper;
        this.dimension = properties.vector().dimension();
    }

    @Override
    public void addDocuments(String namespace, List<VectorDocument> documents) {
        if (documents == null || documents.isEmpty()) {
            return;
        }
        String ns = normalize(namespace);
        for (VectorDocument document : documents) {
            String id = (document.id() == null || document.id().isBlank())
                    ? UUID.randomUUID().toString()
                    : document.id();
            List<Double> vector = (document.vector() == null || document.vector().isEmpty())
                    ? TextVectorizer.vectorize(document.content(), dimension)
                    : document.vector();
            VectorDocument stored = new VectorDocument(id, document.content(), vector, document.metadata());
            store.set(docKey(ns, id), objectMapper.writeValueAsString(stored));
            store.addToSet(idsKey(ns), id);
        }
        log.debug("[VECTOR] 写入 {} 条文档到 namespace={}", documents.size(), ns);
    }

    @Override
    public List<VectorMatch> search(String namespace, String query, int topK) {
        if (topK <= 0 || query == null || query.isBlank()) {
            return List.of();
        }
        String ns = normalize(namespace);
        Set<String> ids = store.members(idsKey(ns));
        if (ids.isEmpty()) {
            return List.of();
        }

        List<Double> queryVector = TextVectorizer.vectorize(query, dimension);
        List<VectorMatch> matches = new ArrayList<>(ids.size());
        for (String id : ids) {
            String json = store.get(docKey(ns, id));
            if (json == null) {
                continue;
            }
            VectorDocument document;
            try {
                document = objectMapper.readValue(json, VectorDocument.class);
            } catch (Exception e) {
                log.warn("[VECTOR] 文档反序列化失败，已跳过 id={}: {}", id, e.getMessage());
                continue;
            }
            double score = CosineSimilarity.of(queryVector, document.vector());
            if (score > MIN_SCORE) {
                matches.add(new VectorMatch(id, document.content(), score));
            }
        }

        matches.sort(Comparator.comparingDouble(VectorMatch::score).reversed());
        List<VectorMatch> result = matches.size() > topK ? new ArrayList<>(matches.subList(0, topK)) : matches;
        log.debug("[VECTOR] 查询 '{}' 命中 {} 条（候选 {} 条）", query, result.size(), matches.size());
        return result;
    }

    @Override
    public int deleteDocuments(String namespace, List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return 0;
        }
        String ns = normalize(namespace);
        int removed = 0;
        for (String id : ids) {
            if (store.get(docKey(ns, id)) != null) {
                removed++;
            }
            store.delete(docKey(ns, id));
            store.removeFromSet(idsKey(ns), id);
        }
        return removed;
    }

    @Override
    public int clear(String namespace) {
        String ns = normalize(namespace);
        Set<String> ids = store.members(idsKey(ns));
        int removed = 0;
        for (String id : ids) {
            if (store.get(docKey(ns, id)) != null) {
                removed++;
            }
            store.delete(docKey(ns, id));
            store.removeFromSet(idsKey(ns), id);
        }
        store.delete(idsKey(ns));
        log.info("[VECTOR] 清空 namespace={}，删除 {} 条", ns, removed);
        return removed;
    }

    @Override
    public String storageType() {
        return store.type().label();
    }

    /** namespace 进 key 前缀，必须挡掉冒号、空格这类会扰乱 key 结构的字符。 */
    private String normalize(String namespace) {
        if (namespace == null || namespace.isBlank()) {
            return "default";
        }
        // 非空 namespace 经过 replaceAll 之后至少剩一个 "_"，不可能变成空串，
        // 所以这里不再判断 cleaned.isEmpty()——那条分支永远走不到。
        String trimmed = namespace.trim().toLowerCase(Locale.ROOT);
        String cleaned = trimmed.replaceAll("[^a-z0-9_-]", "_");
        // 只做字符替换会把不同的中文名压成同一个 key："产品" 与 "订单" 都变成 "__"，
        // 两个业务的数据混在一个库里，在"产品"库能搜到"订单"库的文档。
        // 发生过替换时补一段原串的哈希，既保住可读前缀，又能区分。
        if (cleaned.equals(trimmed)) {
            return cleaned;
        }
        return cleaned + "-" + Integer.toHexString(trimmed.hashCode());
    }

    private String docKey(String namespace, String id) {
        return DOC_KEY.formatted(namespace) + id;
    }

    private String idsKey(String namespace) {
        return IDS_KEY.formatted(namespace);
    }
}