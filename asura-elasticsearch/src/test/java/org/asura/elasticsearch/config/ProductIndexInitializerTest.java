package org.asura.elasticsearch.config;

import org.asura.elasticsearch.domain.Product;
import org.junit.jupiter.api.Test;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;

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
    void createsWhenIndexMissing() {
        when(operations.indexOps(Product.class)).thenReturn(indexOps);
        when(indexOps.exists()).thenReturn(false);
        when(indexOps.createWithMapping()).thenReturn(true);

        initializer.run(null);

        verify(indexOps).createWithMapping();
    }
}