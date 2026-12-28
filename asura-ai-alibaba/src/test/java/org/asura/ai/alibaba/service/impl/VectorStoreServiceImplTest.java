package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.assertj.core.data.Offset;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.service.ResilientStore;
import org.asura.ai.alibaba.service.TextVectorizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class VectorStoreServiceImplTest {

    private ResilientStore kv;
    private VectorStoreServiceImpl store;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties("test", null, new AiProperties.Vector(128));
        kv = new ResilientStore(null);
        store = new VectorStoreServiceImpl(kv, new ObjectMapper(), properties);
        store.addDocuments("default", List.of(
                document("北京今天天气晴，气温 25 度"),
                document("上海明天有雨，记得带伞"),
                document("Spring Boot 自动配置原理")));
    }

    @Test
    @DisplayName("查询词真的参与排序：问天气时天气文档排第一")
    void queryDrivesRanking() {
        List<VectorMatch> matches = store.search("default", "北京天气怎么样", 3);
        assertThat(matches).isNotEmpty();
        assertThat(matches.getFirst().content()).contains("北京今天天气");
        assertThat(matches.getFirst().score()).isGreaterThan(0.0);
    }

    @Test
    @DisplayName("换一个查询词，第一名会变——这是原来最缺的一条")
    void differentQueryGivesDifferentTopResult() {
        String weatherTop = store.search("default", "上海的天气", 1).getFirst().content();
        String techTop = store.search("default", "Spring Boot 怎么自动配置", 1).getFirst().content();

        assertThat(weatherTop).isNotEqualTo(techTop);
        assertThat(techTop).contains("Spring Boot");
    }

    @Test
    @DisplayName("结果按相似度降序：写入顺序从最不像到最像，排序被删掉就会露馅")
    void sortedByScoreDescending() {
        // 这一条原来用默认 namespace 的 3 条文档，而 members() 的迭代顺序就是写入顺序（LinkedHashSet）。
        // 写入顺序什么时候恰好等于"降序"，删掉 sort 也能过——PIT 实测这个变异体时而存活时而被杀（4.6.319）。
        // 所以这里换成独立 namespace，并且**故意按相似度升序写入**：不排序就一定拿到升序结果。
        store.addDocuments("ordered", List.of(
                document("Spring Boot 自动配置原理"),
                document("上海明天有雨，记得带伞"),
                document("北京今天天气晴，气温 25 度")));

        // 第三条（Spring Boot）相似度低于阈值被过滤，剩下的正是"升序写入"的两条：
        // 不排序就会先返回上海、再返回北京
        List<VectorMatch> matches = store.search("ordered", "北京天气怎么样", 3);
        assertThat(matches).hasSizeGreaterThanOrEqualTo(2);
        for (int i = 1; i < matches.size(); i++) {
            assertThat(matches.get(i - 1).score()).isGreaterThan(matches.get(i).score());
        }
        assertThat(matches.getFirst().content()).contains("北京今天天气");
    }

    @Test
    @DisplayName("topK 限制条数，非正数返回空")
    void topKLimits() {
        assertThat(store.search("default", "天气", 1)).hasSize(1);
        assertThat(store.search("default", "天气", 0)).isEmpty();
        assertThat(store.search("default", "天气", -3)).isEmpty();
        assertThat(store.search("default", "  ", 3)).isEmpty();
    }

    @Test
    @DisplayName("namespace 之间数据隔离")
    void isolatesNamespaces() {
        store.addDocuments("other", List.of(document("只有这个命名空间才有的内容")));

        assertThat(store.search("default", "只有这个命名空间才有的内容", 5))
                .noneMatch(match -> match.content().contains("只有这个命名空间"));
        assertThat(store.search("other", "只有这个命名空间才有的内容", 5)).hasSize(1);
    }

    @Test
    @DisplayName("namespace 里的特殊字符被清洗，且不会与「只差分隔符」的另一个名字串库")
    void sanitizesNamespace() {
        store.addDocuments("a:b c", List.of(document("带冒号的命名空间")));

        assertThat(store.search("a:b c", "带冒号的命名空间", 5)).hasSize(1);
        assertThat(store.search("a_b_c", "带冒号的命名空间", 5)).isEmpty();
    }

    @Test
    @DisplayName("清空后检索为空，删除指定文档只影响该文档")
    void clearAndDelete() {
        List<VectorMatch> matches = store.search("default", "天气", 3);
        String id = matches.getFirst().id();

        assertThat(store.deleteDocuments("default", List.of(id))).isEqualTo(1);
        assertThat(store.search("default", "天气", 3))
                .noneMatch(match -> match.id().equals(id));

        assertThat(store.clear("default")).isPositive();
        assertThat(store.search("default", "天气", 3)).isEmpty();
    }

    @Test
    @DisplayName("删除与清空真的落到存储里：文档键连带 id 索引一起删，不留孤儿")
    void deleteAndClearTouchUnderlyingStore() {
        // 只验 search 是不够的：ids 集合里没有这个 id 时 search 本来就不会读到文档，
        // 所以"删文档不删索引""删索引不删文档"两种半截删除都能骗过检索断言，
        // 留下的孤儿数据要等下次同名 id 写入才会被发现。这里直接看底层存储。
        String idsKey = "asura:vector:default:ids";
        String docKeyPrefix = "asura:vector:default:doc:";
        List<VectorMatch> matches = store.search("default", "天气", 3);
        String id = matches.getFirst().id();
        assertThat(kv.get(docKeyPrefix + id)).isNotNull();

        assertThat(store.deleteDocuments("default", List.of(id))).isEqualTo(1);
        assertThat(kv.get(docKeyPrefix + id)).isNull();
        assertThat(kv.members(idsKey)).doesNotContain(id);

        String survivor = store.search("default", "上海", 3).getFirst().id();
        assertThat(store.clear("default")).isPositive();
        assertThat(kv.members(idsKey)).isEmpty();
        assertThat(kv.get(docKeyPrefix + survivor)).isNull();
    }

    @Test
    @DisplayName("全零向量的文档相似度就是 0，不算命中")
    void zeroVectorDocumentIsNotAHit() {
        // 空白文本的向量是全零，余弦相似度 0；命中判据是 score > 0（开区间），
        // 放宽成 >= 就会把这种"什么都不是"的文档当命中返回
        store.addDocuments("zero", List.of(new VectorDocument(null, "   ", null, null)));

        assertThat(store.search("zero", "北京今天天气", 5)).isEmpty();
    }

    @Test
    @DisplayName("写入时 vector 为空会按内容现算，相同内容得分为 1")
    void computesVectorWhenMissing() {
        store.clear("default");
        store.addDocuments("default", List.of(new VectorDocument(null, "完全一致的文本", null, null)));
        assertThat(store.search("default", "完全一致的文本", 1).getFirst().score())
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    @Test
    @DisplayName("空列表与 null 写入都是空操作，不产生脏 key")
    void ignoresEmptyWrites() {
        int before = store.clear("blank");
        store.addDocuments("blank", null);
        store.addDocuments("blank", List.of());

        assertThat(before).isZero();
        assertThat(store.search("blank", "任何文本", 3)).isEmpty();
    }

    @Test
    @DisplayName("id 为空白时自动生成，检索结果里的 id 非空且互不相同")
    void generatesIdWhenBlank() {
        store.addDocuments("auto", List.of(
                new VectorDocument("  ", "第一条", null, null),
                new VectorDocument(null, "第二条", null, null)));

        List<VectorMatch> matches = store.search("auto", "第一条", 2);

        assertThat(matches).isNotEmpty();
        assertThat(matches).allSatisfy(match -> assertThat(match.id()).isNotBlank());
        assertThat(matches).extracting(VectorMatch::id).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("文档 JSON 缺失或损坏时跳过该条，其余结果照常返回")
    void skipsBrokenDocuments() {
        store.addDocuments("broken", List.of(document("正常文档")));
        String goodId = kv.members("asura:vector:broken:ids").iterator().next();

        // 索引里多出一个没有对应文档的 id
        kv.addToSet("asura:vector:broken:ids", "ghost-id");
        // 再放一条坏 JSON
        kv.addToSet("asura:vector:broken:ids", "corrupt-id");
        kv.set("asura:vector:broken:doc:corrupt-id", "{not-json");

        List<VectorMatch> matches = store.search("broken", "正常文档", 5);

        assertThat(matches).extracting(VectorMatch::id).containsExactly(goodId);
    }

    @Test
    @DisplayName("删除不存在的 id 返回 0；ids 为 null/空也是 0")
    void deleteUnknownReturnsZero() {
        assertThat(store.deleteDocuments("default", List.of("no-such-id"))).isZero();
        assertThat(store.deleteDocuments("default", List.of())).isZero();
        assertThat(store.deleteDocuments("default", null)).isZero();
    }

    @Test
    @DisplayName("清空空命名空间返回 0，namespace 为 null 时落到 default")
    void clearEmptyNamespaceAndNullNamespace() {
        assertThat(store.clear("empty-ns")).isZero();

        store.addDocuments(null, List.of(document("没有指定命名空间的文档")));
        assertThat(store.search("default", "没有指定命名空间", 5))
                .extracting(VectorMatch::content)
                .contains("没有指定命名空间的文档");

        assertThat(store.storageType()).isEqualTo("MEMORY");
    }

    private VectorDocument document(String content) {
        return new VectorDocument(null, content, TextVectorizer.vectorize(content, 128), null);
    }

    @Test
    @DisplayName("显式 id 原样保留；显式向量直接用，空列表向量才按内容复算")
    void keepsExplicitIdAndVector() {
        store.clear("explicit");
        List<Double> vector = TextVectorizer.vectorize("显式向量的文档", 128);
        store.addDocuments("explicit", List.of(
                new VectorDocument("doc-1", "显式向量的文档", vector, null),
                new VectorDocument("doc-2", "空向量的文档", List.of(), null)));

        assertThat(store.search("explicit", "显式向量的文档", 2))
                .extracting(VectorMatch::id)
                .contains("doc-1");
        assertThat(store.search("explicit", "空向量的文档", 2).getFirst().score())
                .isCloseTo(1.0, Offset.offset(1e-9));
    }

    @Test
    @DisplayName("query 为 null 时直接返回空，不拿 null 去算相似度")
    void nullQueryReturnsEmpty() {
        assertThat(store.search("default", null, 3)).isEmpty();
    }

    @Test
    @DisplayName("索引里有 id 但文档不存在的，clear 不计数但照样清干净；空白 namespace 落 default")
    void clearCountsOnlyExistingDocuments() {
        kv.addToSet("asura:vector:ghost:ids", "ghost-id");

        assertThat(store.clear("ghost")).isZero();
        assertThat(kv.members("asura:vector:ghost:ids")).isEmpty();

        store.addDocuments("   ", List.of(document("空白命名空间的文档")));
        assertThat(store.search("default", "空白命名空间的文档", 5))
                .extracting(VectorMatch::content)
                .contains("空白命名空间的文档");
    }

    @Test
    @DisplayName("两个中文 namespace 不会因为字符替换而撞成一个库：产品库里搜不到订单库的文档")
    void cjkNamespacesStayIsolated() {
        store.addDocuments("产品", List.of(document("北京天气预报说明")));
        store.addDocuments("订单", List.of(document("订单支付流程说明")));

        List<VectorMatch> inProduct = store.search("产品", "订单支付", 5);
        List<VectorMatch> inOrder = store.search("订单", "订单支付", 5);

        assertThat(inProduct).noneMatch(match -> match.content().contains("订单支付"));
        assertThat(inOrder).anyMatch(match -> match.content().contains("订单支付"));
    }
}
