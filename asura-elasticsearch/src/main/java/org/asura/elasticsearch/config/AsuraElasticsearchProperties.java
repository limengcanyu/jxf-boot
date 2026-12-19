package org.asura.elasticsearch.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Elasticsearch 示例的可调参数。
 *
 * <p>索引名不放在这里：它写在 {@link org.asura.elasticsearch.domain.Product#INDEX_NAME} 上，
 * 和 {@code @Document} 注解同源，避免“配置改了、注解没改”导致读写落到两个索引。</p>
 *
 * @param highlight 高亮标签，测试和前端都依赖它
 * @param defaultPageSize 请求没传 size 时的默认条数
 * @param requestTimeout 单次搜索的超时，超过就降级，别让一次慢查询拖垮整个接口
 */
@ConfigurationProperties("asura.elasticsearch")
public record AsuraElasticsearchProperties(
        @DefaultValue Highlight highlight,
        @DefaultValue("10") int defaultPageSize,
        @DefaultValue("3s") Duration requestTimeout) {

    /** 单页上限，和请求体上的 {@code @Max(100)} 同一个数：两处不一致时以这里为准更安全。 */
    public static final int MAX_PAGE_SIZE = 100;

    /**
     * 绑定阶段就把配错的参数拦下来。
     *
     * <p>不在构造器里校验的话，{@code default-page-size: 0} 会一路活到第一次搜索，
     * 由 {@code PageRequest.of} 抛 {@code IllegalArgumentException}，
     * 再被 {@code ApiExceptionHandler} 翻译成 400「搜索条件非法」——调用方看到的是自己的错，
     * 实际是配置文件写错了，排查方向直接跑偏。</p>
     */
    public AsuraElasticsearchProperties {
        if (highlight == null) {
            highlight = new Highlight("<em>", "</em>");
        }
        if (defaultPageSize < 1 || defaultPageSize > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                    "asura.elasticsearch.default-page-size 必须在 1~" + MAX_PAGE_SIZE + " 之间，当前 " + defaultPageSize);
        }
        if (requestTimeout == null || requestTimeout.isZero() || requestTimeout.isNegative()) {
            throw new IllegalArgumentException(
                    "asura.elasticsearch.request-timeout 必须是正数（如 3s），当前 " + requestTimeout);
        }
    }

    /**
     * @param preTag 高亮起始标签
     * @param postTag 高亮结束标签
     */
    public record Highlight(@DefaultValue("<em>") String preTag, @DefaultValue("</em>") String postTag) {
    }
}