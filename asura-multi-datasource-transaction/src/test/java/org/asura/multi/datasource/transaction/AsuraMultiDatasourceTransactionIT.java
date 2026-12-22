package org.asura.multi.datasource.transaction;

import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.asura.multi.datasource.transaction.service.AggregateService;
import org.asura.multi.datasource.transaction.service.MongoService;
import org.asura.multi.datasource.transaction.service.MysqlService;
import org.asura.multi.datasource.transaction.service.PlatformSalaryItemService;
import org.asura.test.container.AbstractMySQLMongoIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 跨 MySQL / MongoDB 事务的行为测试。
 *
 * <p>这些断言只能在真库上做：H2 没有 {@code bit(1)}、Mongo 事务只在副本集可用。
 * 容器由 {@link AbstractMySQLMongoIntegrationTest} 提供。
 *
 * <p>重点是两条"原实现必然失败"的路径：{@code createAndFail} 原来把异常吞在方法内部，
 * 事务照常提交；{@code aggregate} 原来在方法末尾硬编码抛异常，永远没有成功分支。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Sql(scripts = "/db/schema-mysql.sql")
@Import(AsuraMultiDatasourceTransactionIT.OuterTransactionConfig.class)
class AsuraMultiDatasourceTransactionIT extends AbstractMySQLMongoIntegrationTest {

    /** 模拟"业务方法外面还套着一层 @Transactional"（默认走 MySQL 管理器）。 */
    static class OuterTransactionCaller {

        private final AggregateService aggregateService;

        OuterTransactionCaller(AggregateService aggregateService) {
            this.aggregateService = aggregateService;
        }

        @Transactional
        public void aggregateThenFail(String itemCode) {
            aggregateService.aggregate(itemCode, false);
            throw new IllegalStateException("外层事务失败：MySQL 要回滚");
        }
    }

    @TestConfiguration
    static class OuterTransactionConfig {
        @Bean
        OuterTransactionCaller outerTransactionCaller(AggregateService aggregateService) {
            return new OuterTransactionCaller(aggregateService);
        }
    }

    @Autowired
    private PlatformSalaryItemService platformSalaryItemService;

    @Autowired
    private MysqlService mysqlService;

    @Autowired
    private MongoService mongoService;

    @Autowired
    private AggregateService aggregateService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MongoTemplate mongoTemplate;

    @Autowired
    private OuterTransactionCaller outerTransactionCaller;

    @BeforeEach
    void cleanUp() {
        jdbcTemplate.execute("delete from platform_salary_item");
        mongoTemplate.dropCollection(MongoService.ITEM_RECORD_COLLECTION);
        mongoTemplate.dropCollection(MongoService.EMPLOYEE_COLLECTION);
    }

    @Test
    @DisplayName("写入成功后能查到，事务正常提交")
    void createCommitsRow() {
        PlatformSalaryItem created = platformSalaryItemService.create("ITEM_001", "基本工资");

        assertNotNull(created.getId(), "自增主键应回填");
        PlatformSalaryItem loaded = platformSalaryItemService.getByItemCode("ITEM_001");
        assertNotNull(loaded);
        assertEquals("基本工资", loaded.getItemName());
        assertEquals(1, jdbcTemplate.queryForObject("select count(*) from platform_salary_item", Integer.class));
    }

    @Test
    @DisplayName("写入后抛异常，行必须消失——原实现吞掉异常，这条会红")
    void createAndFailRollsBack() {
        assertThrows(IllegalStateException.class,
                () -> platformSalaryItemService.createAndFail("ITEM_002", "应被回滚"));

        assertNull(platformSalaryItemService.getByItemCode("ITEM_002"));
        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from platform_salary_item", Integer.class));
    }

    @Test
    @DisplayName("改名后抛异常，名称保持原值")
    void renameAndFailRollsBackName() {
        platformSalaryItemService.create("ITEM_003", "旧名称");

        assertThrows(IllegalStateException.class,
                () -> platformSalaryItemService.renameAndFail("ITEM_003", "新名称"));

        assertEquals("旧名称", platformSalaryItemService.getByItemCode("ITEM_003").getItemName());
    }

    @Test
    @DisplayName("只写 MySQL 的路径能落库")
    void saveMysqlRecordWritesRow() {
        assertEquals("success", mysqlService.saveMysqlRecord("ITEM_004"));
        assertNotNull(platformSalaryItemService.getByItemCode("ITEM_004"));
    }

    @Test
    @DisplayName("只写 MongoDB 的路径能落库")
    void saveMongoRecordWritesDocument() {
        mongoService.saveMongoRecord();
        assertEquals(1, mongoService.count(MongoService.EMPLOYEE_COLLECTION));
    }

    @Test
    @DisplayName("跨库写成功：MySQL 与 MongoDB 都有数据")
    void aggregateCommitsBothStores() {
        aggregateService.aggregate("ITEM_005", false);

        assertNotNull(platformSalaryItemService.getByItemCode("ITEM_005"));
        assertEquals(1, mongoService.count(MongoService.ITEM_RECORD_COLLECTION));
    }

    @Test
    @DisplayName("跨库写失败：两个库都要回滚")
    void aggregateRollsBackBothStores() {
        assertThrows(IllegalStateException.class, () -> aggregateService.aggregate("ITEM_006", true));

        assertNull(platformSalaryItemService.getByItemCode("ITEM_006"));
        assertEquals(0, mongoService.count(MongoService.ITEM_RECORD_COLLECTION),
                "MongoDB 侧也必须回滚，否则就是假事务");
    }

    @Test
    @DisplayName("外层已有 MySQL 事务时失败：MongoDB 也不能留下孤儿文档")
    void aggregateInsideOuterTransactionRollsBackBothStores() {
        assertThrows(IllegalStateException.class,
                () -> outerTransactionCaller.aggregateThenFail("ITEM_009"));

        assertNull(platformSalaryItemService.getByItemCode("ITEM_009"), "外层事务回滚，MySQL 不该有行");
        assertEquals(0, mongoService.count(MongoService.ITEM_RECORD_COLLECTION),
                "MySQL 回滚了，MongoDB 却已提交 —— 这是跨了两个库的孤儿文档");
    }

    @Test
    @DisplayName("批量写：多行 MySQL + 一行 MongoDB")
    void saveItemDataWritesBothStores() {
        aggregateService.saveItemData("ITEM_007", "ITEM_008");

        assertNotNull(platformSalaryItemService.getByItemCode("ITEM_007"));
        assertNotNull(platformSalaryItemService.getByItemCode("ITEM_008"));
        assertEquals(1, mongoService.count(MongoService.ITEM_RECORD_COLLECTION));
    }
}
