package org.asura.ai.alibaba.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.asura.ai.alibaba.config.AiProperties;
import org.asura.ai.alibaba.entity.VectorDocument;
import org.asura.ai.alibaba.entity.VectorMatch;
import org.asura.ai.alibaba.support.ResilientStore;
import org.asura.ai.alibaba.support.TextVectorizer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class VectorStoreServiceImplTest {

    private VectorStoreServiceImpl store;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties("test", null, new AiProperties.Vector(128));
        store = new VectorStoreServiceImpl(new ResilientStore(null), new ObjectMapper(), properties);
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
    @DisplayName("结果按相似度降序")
    void sortedByScoreDescending() {
        List<VectorMatch> matches = store.search("default", "上海下雨", 3);
        for (int i = 1; i < matches.size(); i++) {
            assertThat(matches.get(i - 1).score()).isGreaterThanOrEqualTo(matches.get(i).score());
        }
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
    @DisplayName("namespace 里的特殊字符被清洗，不会污染 key 结构")
    void sanitizesNamespace() {
        store.addDocuments("a:b c", List.of(document("带冒号的命名空间")));
        assertThat(store.search("a_b_c", "带冒号的命名空间", 5)).hasSize(1);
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
    @DisplayName("写入时 vector 为空会按内容现算，相同内容得分为 1")
    void computesVectorWhenMissing() {
        store.clear("default");
        store.addDocuments("default", List.of(new VectorDocument(null, "完全一致的文本", null, null)));
        assertThat(store.search("default", "完全一致的文本", 1).getFirst().score())
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
    }

    private VectorDocument document(String content) {
        return new VectorDocument(null, content, TextVectorizer.vectorize(content, 128), null);
    }
}
