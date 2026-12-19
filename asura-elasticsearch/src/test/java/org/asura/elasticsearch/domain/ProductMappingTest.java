package org.asura.elasticsearch.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.InnerField;
import org.springframework.data.elasticsearch.annotations.MultiField;
import org.springframework.data.elasticsearch.annotations.Setting;

/**
 * 索引建模的契约测试。
 *
 * <p>不需要 ES：只校验注解。看着像“测注解”，实际防的是最容易悄悄改坏的两件事——
 * 把 {@code category} 从 Keyword 改成 Text（过滤和聚合立刻全空）、把 date 格式改错（写入直接 400）。</p>
 */
class ProductMappingTest {

    @Test
    @DisplayName("索引名与分片副本数写在注解上，和代码同源")
    void shouldDeclareIndexAndSettings() {
        Document document = Product.class.getAnnotation(Document.class);
        assertThat(document).isNotNull();
        assertThat(document.indexName()).isEqualTo("asura-products");
        // 索引由 ProductIndexInitializer 显式创建，这里必须关掉隐式建索引
        assertThat(document.createIndex()).isFalse();

        Setting setting = Product.class.getAnnotation(Setting.class);
        assertThat(setting).isNotNull();
        assertThat(setting.shards()).isEqualTo((short) 1);
        assertThat(setting.replicas()).isEqualTo((short) 0);
    }

    @Test
    @DisplayName("检索字段用 Text，过滤/排序字段用 Keyword")
    void shouldSeparateTextAndKeywordFields() throws NoSuchFieldException {
        MultiField name = Product.class.getDeclaredField("name").getAnnotation(MultiField.class);
        assertThat(name).as("name 必须同时有分词主字段和 keyword 子字段，否则按名字排序/精确匹配用不了").isNotNull();
        assertThat(name.mainField().type()).isEqualTo(FieldType.Text);
        assertThat(name.otherFields()).extracting(InnerField::suffix).containsExactly("keyword");
        assertThat(name.otherFields()[0].type())
                .as("name.keyword 必须是 Keyword：Text 子字段无法排序")
                .isEqualTo(FieldType.Keyword);

        org.springframework.data.elasticsearch.annotations.Field category =
                Product.class.getDeclaredField("category").getAnnotation(org.springframework.data.elasticsearch.annotations.Field.class);
        assertThat(category.type())
                .as("category 必须是 Keyword：改成 Text 后 term 过滤与 terms 聚合都会失效")
                .isEqualTo(FieldType.Keyword);

        org.springframework.data.elasticsearch.annotations.Field price =
                Product.class.getDeclaredField("price").getAnnotation(org.springframework.data.elasticsearch.annotations.Field.class);
        assertThat(price.type()).as("价格要做 range 查询与 avg 聚合，必须是数值类型").isEqualTo(FieldType.Double);
    }

    @Test
    @DisplayName("时间字段用 date_optional_time，否则带时区的写入会被拒绝")
    void shouldUseOptionalTimeDateFormat() throws NoSuchFieldException {
        org.springframework.data.elasticsearch.annotations.Field createdAt =
                Product.class.getDeclaredField("createdAt").getAnnotation(org.springframework.data.elasticsearch.annotations.Field.class);
        assertThat(createdAt.type()).isEqualTo(FieldType.Date);
        assertThat(createdAt.format()).containsExactly(DateFormat.date_optional_time);
    }
}