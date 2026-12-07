package org.asura.mongodb.repository;

import org.asura.mongodb.domain.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.math.BigDecimal;
import java.util.List;

/**
 * 派生查询 + 分页。复杂聚合放在 service 里用 MongoTemplate 写，别硬塞进方法名。
 */
public interface ProductRepository extends MongoRepository<Product, String> {

    Page<Product> findByCategory(String category, Pageable pageable);

    Page<Product> findByCategoryAndPriceGreaterThanEqual(String category, BigDecimal minPrice, Pageable pageable);

    List<Product> findByTagsContaining(String tag);

    long countByCategory(String category);
}