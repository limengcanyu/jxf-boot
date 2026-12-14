package org.asura.multi.datasource.transaction.service;

import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MongoDB 服务的纯单元测试。
 *
 * <p>三个断言点：写的是哪个集合、文档里带没带租户/公司维度、{@code count} 是否查的是同一个集合名。
 * 集合名写错在真实环境里的表现是"写入成功但查不到"，很难第一眼发现。
 */
class MongoServiceTest {

    private MongoTemplate mongoTemplate;

    private MongoService mongoService;

    @BeforeEach
    void setUp() {
        mongoTemplate = mock(MongoTemplate.class);
        mongoService = new MongoService(mongoTemplate);
    }

    @Test
    @DisplayName("saveMongoRecord 写 employee 集合，并把 tenants/company/员工信息一起带上")
    void saveMongoRecordWritesEmployeeCollection() {
        when(mongoTemplate.insert(any(Document.class), eq(MongoService.EMPLOYEE_COLLECTION)))
                .thenAnswer(invocation -> invocation.getArgument(0, Document.class));

        Document saved = mongoService.saveMongoRecord();

        assertThat(saved.get("tenant_id")).isEqualTo("tenant_000001");
        assertThat(saved.get("employee_id")).isEqualTo("employee_000001");
        assertThat(saved.get("salary_month")).isEqualTo("2019-01");
    }

    @Test
    @DisplayName("saveItemRecord 用调用方给的租户/公司/月份组装文档，写 item_record 集合")
    void saveItemRecordUsesGivenDimensions() {
        when(mongoTemplate.insert(any(Document.class), eq(MongoService.ITEM_RECORD_COLLECTION)))
                .thenAnswer(invocation -> invocation.getArgument(0, Document.class));

        Document saved = mongoService.saveItemRecord("tenant_x", "company_y", "2026-12");

        assertThat(saved.get("tenant_id")).isEqualTo("tenant_x");
        assertThat(saved.get("company_id")).isEqualTo("company_y");
        assertThat(saved.get("month")).isEqualTo("2026-12");
    }

    @Test
    @DisplayName("count 查的就是传进来的集合")
    @SuppressWarnings("unchecked")
    void countDelegatesToNamedCollection() {
        MongoCollection<Document> collection = mock(MongoCollection.class);
        when(mongoTemplate.getCollection(MongoService.ITEM_RECORD_COLLECTION)).thenReturn(collection);
        when(collection.countDocuments()).thenReturn(3L);

        assertThat(mongoService.count(MongoService.ITEM_RECORD_COLLECTION)).isEqualTo(3L);
        verify(mongoTemplate).getCollection(MongoService.ITEM_RECORD_COLLECTION);
    }
}