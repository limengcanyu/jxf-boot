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

    /**
     * @param preTag 高亮起始标签
     * @param postTag 高亮结束标签
     */
    public record Highlight(@DefaultValue("<em>") String preTag, @DefaultValue("</em>") String postTag) {
    }
}