package org.asura.multi.datasource.transaction.service;

import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 跨库聚合服务与只写 MySQL 的服务的纯单元测试。
 *
 * <p>事务编排（开几个、按什么顺序提交/回滚）由 {@code MultiTransactionAopTest} 负责，
 * 这里只管"方法体自己按什么顺序碰了哪些库"——真正两边是否一起回滚只有
 * {@code AsuraMultiDatasourceTransactionIT} 能证。
 */
class AggregateServiceTest {

    private PlatformSalaryItemService salaryItemService;

    private MongoService mongoService;

    private AggregateService aggregateService;

    private MysqlService mysqlService;

    @BeforeEach
    void setUp() {
        salaryItemService = mock(PlatformSalaryItemService.class);
        mongoService = mock(MongoService.class);
        aggregateService = new AggregateService(salaryItemService, mongoService);
        mysqlService = new MysqlService(salaryItemService);
    }

    @Test
    @DisplayName("aggregate 先写 MySQL 再写 Mongo，两个库都用同一套租户/月份维度")
    void aggregateWritesMysqlThenMongo() {
        when(mongoService.saveItemRecord(anyString(), anyString(), anyString())).thenReturn(new Document("_id", "x"));

        aggregateService.aggregate("ITEM_005", false);

        InOrder order = inOrder(salaryItemService, mongoService);
        order.verify(salaryItemService).create("ITEM_005", "aggregate-ITEM_005");
        order.verify(mongoService).saveItemRecord("tenant_001", "company_001", "2020-12");
    }

    @Test
    @DisplayName("failAfter=true 时在写完两个库之后抛异常，异常类型必须是 IllegalStateException（回滚靠它）")
    void aggregateThrowsAfterBothWritesWhenAsked() {
        when(mongoService.saveItemRecord(anyString(), anyString(), anyString())).thenReturn(new Document("_id", "x"));

        assertThatThrownBy(() -> aggregateService.aggregate("ITEM_006", true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("回滚");

        verify(salaryItemService).create(anyString(), anyString());
        verify(mongoService).saveItemRecord(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("saveItemData 每个编码写一行 MySQL，Mongo 只写一条")
    void saveItemDataWritesEveryCodeAndOneDocument() {
        aggregateService.saveItemData("ITEM_007", "ITEM_008", "ITEM_009");

        verify(salaryItemService, times(3)).create(anyString(), anyString());
        verify(mongoService, times(1)).saveItemRecord(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("saveItemData 传空数组时不写 Mongo 也算成功——事务确实开了但没有语句")
    void saveItemDataWithNoCodesStillWritesDocument() {
        aggregateService.saveItemData();

        verify(salaryItemService, never()).create(anyString(), anyString());
        verify(mongoService).saveItemRecord(anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("MysqlService 写成功返回 success，写失败时异常原样抛出（不要吞）")
    void saveMysqlRecordReturnsSuccessAndPropagatesFailure() {
        PlatformSalaryItem row = new PlatformSalaryItem();
        when(salaryItemService.create("ITEM_004", "mysql-ITEM_004")).thenReturn(row);

        assertThat(mysqlService.saveMysqlRecord("ITEM_004")).isEqualTo("success");

        when(salaryItemService.create("ITEM_005", "mysql-ITEM_005"))
                .thenThrow(new IllegalStateException("唯一键冲突"));
        assertThatThrownBy(() -> mysqlService.saveMysqlRecord("ITEM_005"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("MysqlService 只碰 MySQL，不碰 Mongo")
    void saveMysqlRecordDoesNotTouchMongo() {
        when(salaryItemService.create(anyString(), anyString())).thenReturn(new PlatformSalaryItem());

        mysqlService.saveMysqlRecord("ITEM_010");

        verifyNoInteractions(mongoService);
    }

    @Test
    @DisplayName("AggregateService 的失败参数只影响是否抛异常，不影响写库次数")
    void aggregateAlwaysWritesBothStoresExactlyOnce() {
        when(mongoService.saveItemRecord(anyString(), anyString(), anyString())).thenReturn(new Document());

        aggregateService.aggregate("ITEM_011", false);

        verify(salaryItemService, times(1)).create(anyString(), anyString());
        verify(mongoService, times(1)).saveItemRecord(anyString(), anyString(), anyString());
    }
}