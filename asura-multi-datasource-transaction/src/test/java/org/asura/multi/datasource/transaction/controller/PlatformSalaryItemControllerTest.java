package org.asura.multi.datasource.transaction.controller;

import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.asura.multi.datasource.transaction.service.AggregateService;
import org.asura.multi.datasource.transaction.service.MongoService;
import org.asura.multi.datasource.transaction.service.MysqlService;
import org.asura.multi.datasource.transaction.service.PlatformSalaryItemService;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 薪资项接口的纯单元测试：只断言"参数怎么转给服务、空结果怎么变成 404"。
 *
 * <p>直接 {@code new} 控制器，不起 Spring——这里没有切面参与，事务相关行为一律由 IT 覆盖。
 */
class PlatformSalaryItemControllerTest {

    private PlatformSalaryItemService salaryItemService;

    private MysqlService mysqlService;

    private MongoService mongoService;

    private AggregateService aggregateService;

    private PlatformSalaryItemController controller;

    @BeforeEach
    void setUp() {
        salaryItemService = mock(PlatformSalaryItemService.class);
        mysqlService = mock(MysqlService.class);
        mongoService = mock(MongoService.class);
        aggregateService = mock(AggregateService.class);
        controller = new PlatformSalaryItemController(salaryItemService, mysqlService, mongoService, aggregateService);
    }

    @Test
    @DisplayName("create 把两个参数原样交给服务")
    void createDelegatesToService() {
        PlatformSalaryItem row = new PlatformSalaryItem();
        when(salaryItemService.create("ITEM_001", "基本工资")).thenReturn(row);

        assertThat(controller.create("ITEM_001", "基本工资")).isSameAs(row);
    }

    @Test
    @DisplayName("rollback 端点把异常继续抛出去，不能在这里 catch 掉——catch 了事务就不回滚")
    void createAndFailLetsExceptionEscape() {
        org.mockito.Mockito.doThrow(new IllegalStateException("模拟失败"))
                .when(salaryItemService).createAndFail("ITEM_002", "应回滚");

        try {
            controller.createAndFail("ITEM_002", "应回滚");
            org.junit.jupiter.api.Assertions.fail("异常必须冒出去");
        } catch (IllegalStateException expected) {
            assertThat(expected).hasMessage("模拟失败");
        }
    }

    @Test
    @DisplayName("两个 rollback 端点是纯转发：服务不抛就返回 void，不自己编造响应")
    void rollbackEndpointsOnlyDelegate() {
        // 单独测"转发"这一层：服务不抛异常时端点必须正常返回。
        // 若把转发和"异常冒泡"写在一起，方法体只有一条语句且必然抛出，
        // 方法尾部永远不会执行，覆盖率上会长期显示为未覆盖。
        controller.createAndFail("ITEM_002", "应回滚");
        verify(salaryItemService).createAndFail("ITEM_002", "应回滚");

        controller.renameAndFail("ITEM_004", "新名称");
        verify(salaryItemService).renameAndFail("ITEM_004", "新名称");
    }

    @Test
    @DisplayName("rename / renameAndFail 都转给服务，异常也不吞")
    void renameDelegatesAndPropagates() {
        controller.rename("ITEM_003", "新名称");
        verify(salaryItemService).rename("ITEM_003", "新名称");

        org.mockito.Mockito.doThrow(new IllegalArgumentException("薪资项不存在：ITEM_004"))
                .when(salaryItemService).renameAndFail("ITEM_004", "新名称");
        try {
            controller.renameAndFail("ITEM_004", "新名称");
            org.junit.jupiter.api.Assertions.fail("异常必须冒出去");
        } catch (IllegalArgumentException expected) {
            assertThat(expected).hasMessageContaining("ITEM_004");
        }
    }

    @Test
    @DisplayName("mysql 端点直接返回服务的 success 文案")
    void mysqlOnlyReturnsServiceResult() {
        when(mysqlService.saveMysqlRecord("ITEM_005")).thenReturn("success");

        assertThat(controller.mysqlOnly("ITEM_005")).isEqualTo("success");
        verifyNoInteractions(mongoService, aggregateService);
    }

    @Test
    @DisplayName("mongo 端点直接返回插入后的文档（含 _id）")
    void mongoOnlyReturnsSavedDocument() {
        Document saved = new Document("_id", "abc");
        when(mongoService.saveMongoRecord()).thenReturn(saved);

        assertThat(controller.mongoOnly()).isSameAs(saved);
    }

    @Test
    @DisplayName("aggregate 成功后返回 itemCode 与 committed=true")
    void aggregateReturnsCommitFlag() {
        assertThat(controller.aggregate("ITEM_006", false))
                .containsEntry("itemCode", "ITEM_006")
                .containsEntry("committed", true);
        verify(aggregateService).aggregate("ITEM_006", false);
    }

    @Test
    @DisplayName("aggregate 失败时异常冒出去，不会返回一个假的 committed=true")
    void aggregateDoesNotReportSuccessOnFailure() {
        org.mockito.Mockito.doThrow(new IllegalStateException("两边都回滚了"))
                .when(aggregateService).aggregate("ITEM_007", true);

        assertThatThrownBy(() -> controller.aggregate("ITEM_007", true))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("查得到直接返回实体；查不到抛 ResourceNotFoundException（交给 advise 出 404 信封）")
    void getReturnsRowOrThrowsWhenMissing() {
        PlatformSalaryItem row = new PlatformSalaryItem();
        when(salaryItemService.getByItemCode("ITEM_008")).thenReturn(row);
        assertThat(controller.get("ITEM_008")).isSameAs(row);

        when(salaryItemService.getByItemCode("ITEM_009")).thenReturn(null);
        // 原来这里返回 ResponseEntity.notFound().build()：状态码对、body 是空的，
        // 同一个接口的 404 与 409 两套形状。改成抛异常后所有错误走同一条出口。
        assertThatThrownBy(() -> controller.get("ITEM_009"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("薪资项不存在：ITEM_009");
    }
}