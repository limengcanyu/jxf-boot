package org.asura.ai.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 向量存储配置类。
 *
 * <p><b>注意：这里没有真正的向量检索。</b>模块里没有 embedding 模型（DeepSeek 只提供对话接口），
 * 所以 {@code spring-ai-starter-vector-store-redis} 在这个应用里根本装配不起来 —— 它的自动配置要求一个
 * {@code EmbeddingModel}，而自定义的 {@code vectorStore} bean 又会与它撞名导致启动失败（Boot 4 默认禁止覆盖）。
 * 因此这里提供一个纯内存实现，用"关键词命中数"冒充相似度打分，只为让 RAG 链路在没有任何外部依赖时能跑通。
 *
 * <p>换成生产可用的向量库时要动三处：①补一个 embedding 模型（如 spring-ai-starter-model-openai-embedding）
 * 或接入自建 embedding 服务；②把下面的 bean 换成真正的 {@code RedisVectorStore}/{@code PgVectorStore}；
 * ③删掉第 6 节里对检索结果的"关键词打分"假设，改成按 cosine 距离阈值过滤。
 */
@Configuration
public class VectorStoreConfig {

    private static final Logger logger = LoggerFactory.getLogger(VectorStoreConfig.class);

    /**
     * 关键词匹配版的内存 VectorStore。
     * @return VectorStore 实例
     */
    @Bean
    public VectorStore keywordVectorStore() {
        return new KeywordMatchingVectorStore();
    }

    /**
     * 内存实现：{@code ConcurrentHashMap} 存文档，检索时按关键词命中数排序。
     * 进程重启即清空，多实例之间不共享。
     */
    public static class KeywordMatchingVectorStore implements VectorStore {

        private static final Logger logger = LoggerFactory.getLogger(KeywordMatchingVectorStore.class);

        /** 中英缩写互认表，让 "AI" 和 "人工智能" 能互相命中 */
        private static final Map<String, String> SYNONYMS = Map.of(
                "AI", "人工智能",
                "人工智能", "AI",
                "ML", "机器学习",
                "机器学习", "ML",
                "NLP", "自然语言处理",
                "自然语言处理", "NLP",
                "DL", "深度学习",
                "深度学习", "DL"
        );

        /** 文档存储容器，使用文档ID作为键 */
        private final ConcurrentHashMap<String, Document> documents = new ConcurrentHashMap<>();

        /**
         * 添加文档到向量存储
         * @param documents 要添加的文档列表
         */
        @Override
        public void add(List<Document> documents) {
            int count = 0;
            for (Document doc : documents) {
                String id = doc.getId();
                this.documents.put(id, doc);
                count++;
            }
            logger.info("向量存储新增文档: {} 条，当前总数: {}", count, this.documents.size());
        }

        /**
         * 根据文档ID列表删除文档
         * @param idList 要删除的文档ID列表
         */
        @Override
        public void delete(List<String> idList) {
            idList.forEach(documents::remove);
        }

        /**
         * 按过滤表达式删除。这个内存实现做不到，明确抛出来。
         *
         * <p>原来是个空方法：调用方（比如 RAG advisor 的清理、或按元数据批量删）以为删掉了，
         * 实际上索引里一条不少，检索还会返回"已删除"的文档。静默不做事比抛异常危险得多——
         * 换成真正的向量库时同样一行代码会正常删除，行为差异只在"用了这个实现"时才暴露。
         * @param expression 过滤表达式
         */
        @Override
        public void delete(@NonNull Filter.Expression expression) {
            throw new UnsupportedOperationException(
                    "KeywordMatchingVectorStore 不支持按过滤表达式删除，请用 delete(List<String>) 按 id 删，"
                            + "或换成支持过滤删除的向量库实现");
        }

        /**
         * 执行相似度搜索
         * 根据查询问题检索相关文档，支持同义词匹配
         * @param request 搜索请求，包含查询问题和返回数量
         * @return 检索到的相关文档列表
         */
        @NonNull
        @Override
        public List<Document> similaritySearch(SearchRequest request) {
            String query = request.getQuery();
            List<Document> allDocs = new ArrayList<>(documents.values());

            if (allDocs.isEmpty()) {
                logger.info("向量存储为空，检索直接返回空列表");
                return List.of();
            }

            // 带分数排序；0 分的不返回 —— 原来不看分数，问什么都返回前 topK 条，
            // 等于"永远有答案"，把检索质量问题掩盖掉了
            List<Map.Entry<Document, Integer>> scored = new ArrayList<>();
            for (Document doc : allDocs) {
                int score = countKeywordMatches(doc.getText(), query);
                if (score > 0) {
                    scored.add(Map.entry(doc, score));
                }
            }
            scored.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));

            int topK = Math.min(request.getTopK(), scored.size());
            List<Document> result = scored.subList(0, Math.max(0, topK)).stream()
                    .map(Map.Entry::getKey)
                    .toList();

            logger.info("检索 query=\"{}\"：库内 {} 条，命中 {} 条，返回 {} 条",
                    query, allDocs.size(), scored.size(), result.size());
            return result;
        }

        /**
         * 关键词打分。中文没有空格，纯按空白切词必然只得到整句、一条都命中不了，
         * 所以这里做三层：整串命中给大权重、空白/标点切词（覆盖英文）、中文二元组（覆盖中文）。
         */
        private int countKeywordMatches(String text, String query) {
            if (text == null || query == null || query.isBlank()) {
                return 0;
            }
            String q = query.trim();
            int score = 0;

            if (text.contains(q)) {
                score += 10;
            }

            for (String word : q.split("[\\s\\p{Punct}]+")) {
                if (word.isEmpty()) {
                    continue;
                }
                if (text.contains(word)) {
                    score++;
                }
                String synonym = getSynonym(word);
                if (synonym != null && text.contains(synonym)) {
                    score++;
                }
            }

            for (int i = 0; i + 2 <= q.length(); i++) {
                String bigram = q.substring(i, i + 2);
                if (isCjk(bigram) && text.contains(bigram)) {
                    score++;
                }
            }
            return score;
        }

        /** 两个字符都是汉字（含中日韩统一表意文字基本区）时才算中文二元组 */
        private boolean isCjk(String s) {
            for (int i = 0; i < s.length(); i++) {
                if (Character.UnicodeScript.of(s.charAt(i)) != Character.UnicodeScript.HAN) {
                    return false;
                }
            }
            return true;
        }

        /**
         * 获取关键词的同义词
         * 支持AI领域常见缩写与全称的映射
         * @param word 关键词
         * @return 同义词，如果没有则返回null
         */
        private String getSynonym(String word) {
            return SYNONYMS.get(word);
        }
    }
}