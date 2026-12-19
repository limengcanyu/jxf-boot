package org.asura.elasticsearch.repository;

import java.util.List;
import org.asura.elasticsearch.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.annotations.Query;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

/**
 * 声明式仓库。
 *
 * <p>能覆盖“按字段等值/区间查、分页”这类简单场景，方法名即查询条件，和 JPA 手感一致。
 * 复杂查询（多字段相关性、高亮、聚合）交给 {@code ProductSearchService} 里的 NativeQuery——
 * 在方法名里拼 {@code findByNameContainingAndPriceBetween...} 只会写出无法维护的怪物。</p>
 */
public interface ProductRepository extends ElasticsearchRepository<Product, String> {

    /** 派生查询：字段等值 + 分页 */
    Page<Product> findByCategory(String category, Pageable pageable);

    /** 派生查询：区间 + 排序，排序由 Pageable 的 Sort 带进来 */
    List<Product> findByPriceBetween(double min, double max);

    /** 原生 DSL：派生查询表达不了的条件（这里演示区间 + 字段提升）只能手写 JSON */
    @Query("""
            {
              "bool": {
                "must": [ { "multi_match": { "query": "?0", "fields": ["name^3", "description"] } } ],
                "filter": [ { "term": { "category": "?1" } } ]
              }
            }
            """)
    List<Product> searchInCategory(String keyword, String category);
}