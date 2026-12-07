package org.asura.elasticsearch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Elasticsearch 示例：索引建模、声明式仓库、NativeQuery 搜索（高亮/排序/分页）、聚合统计。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class AsuraElasticsearchApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraElasticsearchApplication.class, args);
    }

}