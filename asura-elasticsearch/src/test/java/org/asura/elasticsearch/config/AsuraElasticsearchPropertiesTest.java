package org.asura.elasticsearch.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 配置的下界。
 *
 * <p>{@code default-page-size: 0} 这类值不校验的话不会在启动时报错，而是等第一个请求进来时由
 * {@code PageRequest.of} 抛 {@code IllegalArgumentException}，再被异常处理器翻成 400
 * “搜索条件非法”——把配置错误甩锅给调用方，是最难查的一类问题。</p>
 */
class AsuraElasticsearchPropertiesTest {

    @Test
    @DisplayName("正常值原样绑定，highlight 缺省时给 <em> 标签")
    void bindsValidValues() {
        AsuraElasticsearchProperties props = new AsuraElasticsearchProperties(
                null, 20, Duration.ofSeconds(2));

        assertThat(props.defaultPageSize()).isEqualTo(20);
        assertThat(props.requestTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(props.highlight().preTag()).isEqualTo("<em>");
        assertThat(props.highlight().postTag()).isEqualTo("</em>");
    }

    @Test
    @DisplayName("页大小 0 / 负数 / 超过上限都在绑定阶段被拒")
    void rejectsInvalidPageSize() {
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(null, 0, Duration.ofSeconds(3)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("default-page-size");
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(null, -5, Duration.ofSeconds(3)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(
                null, AsuraElasticsearchProperties.MAX_PAGE_SIZE + 1, Duration.ofSeconds(3)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("页大小两个合法端点 1 与 MAX_PAGE_SIZE 都能绑定")
    void acceptsBoundaryPageSizes() {
        // `defaultPageSize < 1` 改 `<= 1` / `> MAX` 改 `>= MAX` 会把这两个合法值误拒，
        // 而原来只测了 0、-5、MAX+1 三个越界侧，两个端点都空着
        assertThat(new AsuraElasticsearchProperties(null, 1, Duration.ofSeconds(3)).defaultPageSize())
                .isEqualTo(1);
        assertThat(new AsuraElasticsearchProperties(
                null, AsuraElasticsearchProperties.MAX_PAGE_SIZE, Duration.ofSeconds(3)).defaultPageSize())
                .isEqualTo(AsuraElasticsearchProperties.MAX_PAGE_SIZE);
    }

    @Test
    @DisplayName("超时为 0 或负数时拒绝：设成 0 等于把每次查询都判死")
    void rejectsNonPositiveTimeout() {
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(null, 10, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("request-timeout");
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(null, 10, Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AsuraElasticsearchProperties(null, 10, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}