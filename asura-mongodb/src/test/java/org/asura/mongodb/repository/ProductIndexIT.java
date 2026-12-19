package org.asura.mongodb.repository;

import org.asura.mongodb.domain.Product;
import org.asura.test.container.AbstractMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Sort;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexInfo;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 索引注解到底有没有落到库里。
 *
 * <p>这是本模块最容易"看起来有、其实没有"的地方：{@code @Indexed} / {@code @CompoundIndex}
 * 写在实体上完全不报错，但 Spring Data MongoDB 5.x 的 {@code MongoMappingContext.autoIndexCreation}
 * 默认是 false，而 Boot 的 {@code spring.data.mongodb.auto-index-creation} 不配就用这个默认值。
 * 结果就是注解全白写、查询全表扫，压测时才发现。
 * 只有真的去问数据库要索引列表才能验证，仓储查回来永远是"对的"。</p>
 */
@SpringBootTest
class ProductIndexIT extends AbstractMongoIntegrationTest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private ProductRepository productRepository;

    @BeforeEach
    void touchCollection() {
        // 索引创建挂在实体被解析的时机上，先碰一次仓储，确保 Product 已经进入 MappingContext
        productRepository.count();
    }

    @Test
    @DisplayName("@Indexed 生成 name 单字段索引")
    void createsSingleFieldIndex() {
        List<IndexInfo> indexes = mongoTemplate.indexOps(Product.class).getIndexInfo();

        assertThat(indexes)
                .filteredOn(index -> index.getIndexFields().size() == 1
                        && "name".equals(index.getIndexFields().get(0).getKey()))
                .isNotEmpty();
    }

    @Test
    @DisplayName("@CompoundIndex 生成 idx_category_price（category 升序 + price 降序）")
    void createsCompoundIndex() {
        List<IndexInfo> indexes = mongoTemplate.indexOps(Product.class).getIndexInfo();

        IndexInfo compound = indexes.stream()
                .filter(index -> "idx_category_price".equals(index.getName()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少复合索引 idx_category_price，"
                        + "检查 spring.data.mongodb.auto-index-creation 是否打开"));

        assertThat(compound.getIndexFields()).hasSize(2);
        assertThat(compound.getIndexFields().get(0).getKey()).isEqualTo("category");
        assertThat(compound.getIndexFields().get(0).getDirection()).isEqualTo(Sort.Direction.ASC);
        assertThat(compound.getIndexFields().get(1).getKey()).isEqualTo("price");
        assertThat(compound.getIndexFields().get(1).getDirection()).isEqualTo(Sort.Direction.DESC);
    }

    @Test
    @DisplayName("分类过滤 + 价格倒序的查询能用上复合索引")
    void compoundIndexCoversSearchQuery() {
        List<IndexInfo> indexes = mongoTemplate.indexOps(Product.class).getIndexInfo();

        // 派生查询 findByCategoryAndPriceGreaterThanEqual 的字段顺序必须与索引前缀一致才走索引
        assertThat(indexes).anySatisfy(index -> {
            assertThat(index.getIndexFields().get(0).getKey()).isEqualTo("category");
            assertThat(index.getIndexFields().get(1).getKey()).isEqualTo("price");
        });
    }
}