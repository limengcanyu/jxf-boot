package org.asura.elasticsearch.config;

import org.asura.elasticsearch.domain.Product;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 启动建索引：已存在就跳过，不存在才按 mapping 建。
 *
 * <p>这条 if 很重要——没有它，每次重启都会对已有索引再走一遍创建，
 * ES 会回 400 resource_already_exists_exception，启动直接失败。
 */
class ProductIndexInitializerTest {

    private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);
    private final IndexOperations indexOps = mock(IndexOperations.class);
    private final ProductIndexInitializer initializer = new ProductIndexInitializer(operations);

    @Test
    void skipsWhenIndexExists() {
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(indexOps.exists()).thenReturn(true);

        initializer.run(null);

        verify(indexOps, never()).createWithMapping();
    }

    @Test
    @DisplayName("createWithMapping 返回 false（没建出来）时拒绝启动，而不是只打一行日志")
    void failsFastWhenCreationReturnsFalse() {
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(indexOps.exists()).thenReturn(false);
        when(indexOps.createWithMapping()).thenReturn(false);

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(Product.INDEX_NAME);
    }

    @Test
    @DisplayName("建索引抛异常时带上索引名，别让 ES 连接问题埋成 Bean 创建失败")
    void wrapsCreationFailure() {
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(indexOps.exists()).thenReturn(false);
        when(indexOps.createWithMapping()).thenThrow(new IllegalStateException("connect timed out"));

        assertThatThrownBy(() -> initializer.run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(Product.INDEX_NAME)
                // 根因要挂在 cause 上，别被自己的包装消息吃掉
                .hasRootCauseMessage("connect timed out");
    }

    @Test
    void createsWhenIndexMissing() {
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(indexOps.exists()).thenReturn(false);
        when(indexOps.createWithMapping()).thenReturn(true);

        initializer.run(null);

        verify(indexOps).createWithMapping();
    }
}