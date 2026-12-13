package org.asura.modulith.structure.inventory;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 库存表访问，跑真实 H2。
 *
 * <p>核心是一条 SQL：{@code UPDATE ... WHERE stock >= :quantity}。用"先查再改"会超卖，
 * 这里直接对数据库验证两件事——够的时候扣、不够的时候一行都不改。
 */
class InventoryRepositoryTest {

    private InventoryRepository repository;
    private JdbcClient jdbc;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:stock-" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        new ResourceDatabasePopulator(new ClassPathResource("db/schema.sql")).execute(dataSource);
        jdbc = JdbcClient.create(dataSource);
        jdbc.sql("INSERT INTO product (id, name, stock) VALUES (1, '机械键盘', 5), (2, '售罄显示器', 0)").update();
        repository = new InventoryRepository(jdbc);
    }

    @Test
    @DisplayName("库存够：扣减成功，库存真的少了")
    void decreaseWhenEnough() {
        assertThat(repository.decrease(1L, 3)).isEqualTo(1);
        assertThat(repository.findStock(1L)).contains(2);

        // 刚好扣到 0 也算成功
        assertThat(repository.decrease(1L, 2)).isEqualTo(1);
        assertThat(repository.findStock(1L)).contains(0);
    }

    @Test
    @DisplayName("库存不够 / 商品不存在：影响 0 行，库存不被扣成负数")
    void decreaseWhenNotEnough() {
        assertThat(repository.decrease(1L, 6)).isZero();
        assertThat(repository.findStock(1L)).contains(5);

        assertThat(repository.decrease(2L, 1)).isZero();
        assertThat(repository.findStock(2L)).contains(0);

        assertThat(repository.decrease(999L, 1)).isZero();
    }

    @Test
    @DisplayName("stock 与 name 分别查，缺字段时返回空 Optional")
    void findStockAndName() {
        assertThat(repository.findStock(1L)).contains(5);
        assertThat(repository.findName(1L)).contains("机械键盘");

        assertThat(repository.findStock(999L)).isEmpty();
        assertThat(repository.findName(999L)).isEmpty();
    }
}