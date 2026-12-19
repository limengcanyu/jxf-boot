package org.asura.elasticsearch.domain;

import java.time.Instant;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.InnerField;
import org.springframework.data.elasticsearch.annotations.MultiField;
import org.springframework.data.elasticsearch.annotations.Setting;

/**
 * 商品索引文档。
 *
 * <p>ES 里没有 join，字段类型决定能做什么查询，比 MySQL 的表结构更不能靠“后补”：</p>
 * <ul>
 *   <li>{@code Text}：会分词，能全文检索，但**不能**用来精确过滤/排序/聚合（"机械键盘"会被拆成词条）</li>
 *   <li>{@code Keyword}：整串不拆，用于精确过滤、排序、聚合（分类、标签、状态码都该用它）</li>
 *   <li>同一个字段既要分词又要精确匹配时，用多字段：{@code text} + {@code fields = @Field(name = "name.keyword", type = Keyword)}}</li>
 * </ul>
 *
 * <p>{@code createIndex = false}：索引由 {@code ProductIndexInitializer} 显式创建，
 * 便于把分片/副本、mapping 变更放到可审查的代码里，而不是依赖框架隐式建索引。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(indexName = Product.INDEX_NAME, createIndex = false)
// 分片/副本在 6.x 从 @Document 移到了 @Setting；1 分片 0 副本只为本地跑得动，生产别照抄
@Setting(shards = 1, replicas = 0)
public class Product {

    public static final String INDEX_NAME = "asura-products";

    @Id
    private String id;

    /**
     * 商品名：分词检索的主力字段（{@code name}），同时带一个 keyword 子字段（{@code name.keyword}）用于精确匹配/排序。
     *
     * <p>注释原来就写着"提供 keyword 子字段"，但注解里并没有——照着注释写
     * {@code Sort.by("name.keyword")} 会让 ES 回 {@code No mapping found for [name.keyword]}。
     * 多字段只能用 {@link MultiField} 声明，{@code @Field.fields} 不会自动补父字段前缀。</p>
     */
    @MultiField(
            mainField = @Field(type = FieldType.Text, analyzer = "standard"),
            otherFields = @InnerField(suffix = "keyword", type = FieldType.Keyword))
    private String name;

    /** 描述：参与全文检索，权重低于 name */
    @Field(type = FieldType.Text)
    private String description;

    /** 分类：只做精确过滤和聚合，不要用 Text */
    @Field(type = FieldType.Keyword)
    private String category;

    /** 标签：数组本身就是多值字段，Keyword 才支持 terms 过滤 */
    @Field(type = FieldType.Keyword)
    private List<String> tags;

    /** 价格：数值类型才能做 range 查询和排序、avg 聚合 */
    @Field(type = FieldType.Double)
    private double price;

    @Field(type = FieldType.Integer)
    private int stock;

    /**
     * 时间：存 UTC 的 Instant，别存 LocalDateTime。
     *
     * <p>踩过：LocalDateTime + date_optional_time 在 6.x 里会被写成纯日期 "2026-12-05"，读回来直接报
     * Unable to convert value。时间一律存 Instant（带 Z 的 UTC），展示时再按用户时区格式化。</p>
     */
    @Field(type = FieldType.Date, format = DateFormat.date_optional_time)
    private Instant createdAt;
}