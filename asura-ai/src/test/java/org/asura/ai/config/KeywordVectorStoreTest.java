package org.asura.ai.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 内存版 VectorStore 的检索行为。
 *
 * <p>这个实现是"关键词打分"而不是向量相似度，所以测试重点不是精确排序，
 * 而是三条容易被写坏的性质：中文能命中、不相关的不返回、删除真的删掉。
 */
class KeywordVectorStoreTest {

    private final VectorStore store = new VectorStoreConfig().keywordVectorStore();

    private static Document doc(String id, String text) {
        return new Document(id, text, Map.of("source", "test"));
    }

    @Test
    void chineseQueryMatchesWithoutSpaces() {
        store.add(List.of(
                doc("1", "机器学习是AI的核心技术之一，包括监督学习和强化学习。"),
                doc("2", "容器化技术可以简化应用部署和管理。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("机器学习").topK(5).build());

        assertThat(hits).hasSize(1);
        assertThat(hits.get(0).getId()).isEqualTo("1");
    }

    @Test
    void unrelatedQueryReturnsEmptyInsteadOfTopK() {
        store.add(List.of(doc("1", "产品设计原则包括用户中心设计。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("量子计算").topK(5).build());

        assertThat(hits).isEmpty();
    }

    @Test
    void wholeSentenceHitOutranksPartialBigramHit() {
        store.add(List.of(
                doc("exact", "本白皮书介绍微服务架构的拆分原则。"),
                doc("partial", "架构这个词经常被滥用，微服务只是其中一种。")));

        List<Document> hits = store.similaritySearch(SearchRequest.builder().query("微服务架构").topK(2).build());

        assertThat(hits).hasSize(2);
        assertThat(hits.get(0).getId()).isEqualTo("exact");
    }

    @Test
    void deleteRemovesFromIndex() {
        store.add(List.of(doc("1", "待删除的文档内容")));
        store.delete(List.of("1"));

        assertThat(store.similaritySearch(SearchRequest.builder().query("待删除").topK(5).build())).isEmpty();
    }

    @Test
    void emptyStoreReturnsEmptyList() {
        assertThat(store.similaritySearch(SearchRequest.builder().query("任意").topK(5).build())).isEmpty();
    }

    @Test
    @DisplayName("按过滤表达式删除：明确抛 UnsupportedOperationException，而不是假装删了")
    void deleteByFilterExpressionFailsLoudly() {
        store.add(List.of(new Document("保留我")));

        // 原来这里是空方法：调用方以为删掉了，索引里一条不少，RAG 还会返回"已删除"的文档。
        // 换成真向量库后同一行代码会正常删除，这种差异如果靠返回值判断根本发现不了。
        assertThatThrownBy(() -> store.delete((org.springframework.ai.vectorstore.filter.Filter.Expression) null))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("不支持按过滤表达式删除");

        assertThat(store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query("保留").topK(5).build()))
                .as("抛异常也不该顺手把数据删了")
                .isNotEmpty();
    }

    @Test
    @DisplayName("中英混合的二元组要整体判断：\"询A\" 第二个字不是汉字，不算中文二元组")
    void mixedBigramsRequireBothCharsHan() {
        store.add(List.of(new Document("我们提供咨询与落地实施服务")));

        // "咨询AI" 的二元组是 "咨询"（命中）与 "询A"（半汉字，必须跳过）。
        // isCjk 若只看第一个字符，"询A" 会被当成中文二元组，打分虚高
        assertThat(store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query("咨询AI").topK(5).build()))
                .as("真正该命中的是 \"咨询\" 那个二元组")
                .isNotEmpty();
    }

    @Test
    @DisplayName("正文或查询为 null 时打分返回 0：入库脏数据不该把检索炸掉")
    void nullTextOrQueryScoresZero() throws Exception {
        // SearchRequest 与 Document 都不接受 null（Spring AI 内部有非空断言），
        // 所以这两个守卫只能直接调私有方法验证
        var method = store.getClass().getDeclaredMethod("countKeywordMatches", String.class, String.class);
        method.setAccessible(true);

        assertThat((Integer) method.invoke(store, null, "咨询")).isZero();
        assertThat((Integer) method.invoke(store, "我们提供咨询", null)).isZero();
    }

    @Test
    @DisplayName("空查询/空白查询得 0 分，不会命中任何文档")
    void blankQueryMatchesNothing() {
        store.add(List.of(new Document("人工智能白皮书")));

        assertThat(store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query("   ").topK(5).build())).isEmpty();
    }

    @Test
    @DisplayName("标点分隔的词逐个参与打分，空片段被跳过")
    void punctuationSeparatedWordsAreScoredIndividually() {
        store.add(List.of(new Document("机器学习和人工智能的关系")));

        // 逗号+空格切出两个词，其中一个是空片段
        assertThat(store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query("机器学习,  人工智能").topK(5).build())).isNotEmpty();
    }

    @Test
    @DisplayName("前导标点切出的空片段被跳过，同义词也算命中")
    void skipsEmptyTokenAndScoresSynonyms() {
        store.add(List.of(new Document("人工智能白皮书")));

        // ",AI" 以逗号开头：切出 ["", "AI"]，第一个空片段走 continue；
        // "AI" 在正文里不存在，但同义词表映射到"人工智能"，靠这一条加分才命中
        assertThat(store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
                .query(",AI").topK(5).build())).isNotEmpty();
    }

    @Test
    @DisplayName("打分口径：整串 10 分、词命中 1 分、中文二元组每个 1 分，空片段不加分")
    void scoreCompositionIsPinned() throws Exception {
        // 只看"命中/未命中"是杀不掉打分变异的：分数只在排序里体现，
        // 而排序差异在库里只有一两条文档时根本看不出来
        assertThat(score("人工智能白皮书", ",AI"))
                .as("空片段若被当成\"正文包含空串\"，会白送 1 分")
                .isEqualTo(1);
        assertThat(score("我们提供咨询与落地实施服务", "咨询"))
                .as("整串 10 + 词 1 + 二元组 1；两个字的查询也必须产出二元组")
                .isEqualTo(12);
        assertThat(score("我们提供咨询AI落地", "咨询AI"))
                .as("\"询A\" 半汉字不算中文二元组，算进去就是虚高分")
                .isEqualTo(12);
    }

    @Test
    @DisplayName("得分高的必须排前面：不受 ConcurrentHashMap 迭代顺序影响")
    void higherScoreAlwaysComesFirst() {
        // 两个库只是把同一对 key 的内容互换位置：ConcurrentHashMap 的迭代顺序只取决于 key，
        // 所以比较器一旦不看分数（或干脆不排序），必然有一个库的顺序是反的
        VectorStore highFirst = new VectorStoreConfig().keywordVectorStore();
        highFirst.add(List.of(
                doc("x", "本白皮书介绍微服务架构的拆分原则。"),
                doc("y", "架构这个词经常被滥用。")));
        VectorStore lowFirst = new VectorStoreConfig().keywordVectorStore();
        lowFirst.add(List.of(
                doc("x", "架构这个词经常被滥用。"),
                doc("y", "本白皮书介绍微服务架构的拆分原则。")));

        SearchRequest request = SearchRequest.builder().query("微服务架构").topK(2).build();

        assertThat(highFirst.similaritySearch(request)).extracting(Document::getId).containsExactly("x", "y");
        assertThat(lowFirst.similaritySearch(request)).extracting(Document::getId).containsExactly("y", "x");
    }

    private int score(String text, String query) throws Exception {
        var method = store.getClass().getDeclaredMethod("countKeywordMatches", String.class, String.class);
        method.setAccessible(true);
        return (Integer) method.invoke(store, text, query);
    }

    @Test
    @DisplayName("add 的日志条数等于本次入库条数：运维靠这行日志核对批量导入")
    void addLogsAccurateCount() {
        var logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(store.getClass());
        var logs = new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        logs.start();
        logger.addAppender(logs);
        try {
            store.add(List.of(doc("1", "第一份"), doc("2", "第二份")));
        } finally {
            logger.detachAppender(logs);
        }

        assertThat(logs.list).extracting(ch.qos.logback.classic.spi.ILoggingEvent::getFormattedMessage)
                .anySatisfy(message -> assertThat(message).contains("新增文档: 2 条"));
    }
}
