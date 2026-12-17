package org.asura.modulith.structure.inventory;

import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 库存表访问，跑真实 MySQL（Testcontainers）。
 *
 * <p>核心是一条 SQL：{@code UPDATE ... WHERE stock >= :quantity}。用"先查再改"会超卖，
 * 这里直接对数据库验证两件事——够的时候扣、不够的时候一行都不改。
 *
 * <p>商品用随机 ID 现场插入：整库被同一轮的其它 IT 共用，写死 1 号商品会和下单用例互相踩。
 */
class InventoryRepositoryIT extends AbstractMySQLIntegrationTest {

    private static final long PRODUCT_OK = ThreadLocalRandom.current().nextLong(1_000_000, 500_000_000);
    private static final long PRODUCT_EMPTY = PRODUCT_OK + 1;
    private static final long PRODUCT_MISSING = PRODUCT_OK + 2;

    private InventoryRepository repository;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                mysql().getJdbcUrl(), mysql().getUsername(), mysql().getPassword());
        // 建表脚本是 CREATE TABLE IF NOT EXISTS，与其它 IT 共用同一个库也不会互相破坏
        new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(dataSource);
        JdbcClient jdbc = JdbcClient.create(dataSource);
        jdbc.sql("DELETE FROM product WHERE id IN (:id1, :id2)").param("id1", PRODUCT_OK)
                .param("id2", PRODUCT_EMPTY).update();
        jdbc.sql("INSERT INTO product (id, name, stock) VALUES (:id1, '机械键盘', 5), (:id2, '售罄显示器', 0)")
                .param("id1", PRODUCT_OK).param("id2", PRODUCT_EMPTY).update();
        repository = new InventoryRepository(jdbc);
    }

    @Test
    @DisplayName("库存够：扣减成功，库存真的少了")
    void decreaseWhenEnough() {
        assertThat(repository.decrease(PRODUCT_OK, 3)).isEqualTo(1);
        assertThat(repository.findStock(PRODUCT_OK)).contains(2);

        // 刚好扣到 0 也算成功
        assertThat(repository.decrease(PRODUCT_OK, 2)).isEqualTo(1);
        assertThat(repository.findStock(PRODUCT_OK)).contains(0);
    }

    @Test
    @DisplayName("库存不够 / 商品不存在：影响 0 行，库存不被扣成负数")
    void decreaseWhenNotEnough() {
        assertThat(repository.decrease(PRODUCT_OK, 6)).isZero();
        assertThat(repository.findStock(PRODUCT_OK)).contains(5);

        assertThat(repository.decrease(PRODUCT_EMPTY, 1)).isZero();
        assertThat(repository.findStock(PRODUCT_EMPTY)).contains(0);

        assertThat(repository.decrease(PRODUCT_MISSING, 1)).isZero();
    }

    @Test
    @DisplayName("数量为 0 或负数：影响 0 行，库存不会被反向加回去")
    void decreaseWithNonPositiveQuantityChangesNothing() {
        // 没有 `:quantity > 0` 时，stock >= -5 恒成立，UPDATE 会让库存从 5 变成 10
        assertThat(repository.decrease(PRODUCT_OK, -5)).isZero();
        assertThat(repository.findStock(PRODUCT_OK)).contains(5);

        assertThat(repository.decrease(PRODUCT_OK, 0)).isZero();
        assertThat(repository.findStock(PRODUCT_OK)).contains(5);
    }

    @Test
    @DisplayName("stock 与 name 分别查，缺字段时返回空 Optional")
    void findStockAndName() {
        assertThat(repository.findStock(PRODUCT_OK)).contains(5);
        assertThat(repository.findName(PRODUCT_OK)).contains("机械键盘");

        assertThat(repository.findStock(PRODUCT_MISSING)).isEmpty();
        assertThat(repository.findName(PRODUCT_MISSING)).isEmpty();
    }
}