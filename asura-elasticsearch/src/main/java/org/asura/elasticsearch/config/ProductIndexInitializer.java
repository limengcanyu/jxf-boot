package org.asura.elasticsearch.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.elasticsearch.domain.Product;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.stereotype.Component;

/**
 * 启动时确保索引存在。
 *
 * <p>为什么不用 {@code @Document(createIndex = true)}：框架建索引发生在仓库初始化阶段，
 * 出错只是抛个 Bean 创建异常，很难看出是 ES 连不上还是 mapping 写错。这里显式建，
 * 顺便在日志里打出索引名与分片数，排查时一眼能看到连的是哪个集群。</p>
 *
 * <p><b>注意 mapping 是不可变的</b>：已存在的字段改类型（Text → Keyword）不会被自动迁移，
 * 必须新建索引 + reindex。本类只在索引不存在时创建，不做“热改”。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProductIndexInitializer implements ApplicationRunner {

    private final ElasticsearchOperations operations;

    @Override
    public void run(ApplicationArguments args) {
        IndexOperations indexOps = operations.indexOps(Product.class);
        if (indexOps.exists()) {
            log.info("索引 {} 已存在，跳过创建", Product.INDEX_NAME);
            return;
        }
        // createWithMapping：分片/副本取自 @Document，字段 mapping 取自实体上的 @Field
        boolean created = indexOps.createWithMapping();
        log.info("索引 {} 创建{}", Product.INDEX_NAME, created ? "成功" : "失败");
    }
}