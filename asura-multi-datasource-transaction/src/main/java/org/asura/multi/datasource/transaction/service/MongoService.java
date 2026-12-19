package org.asura.multi.datasource.transaction.service;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

/**
 * 只操作 MongoDB 的服务。
 *
 * <p>原来的 {@code MongoService} + {@code MongoServiceImpl} + {@code EmployeeService} +
 * {@code EmployeeServiceImpl} 四层里，前两个只是转发后两个的一行调用，没有额外逻辑，合并成一个类。
 */
@Service
public class MongoService {

    private static final Logger log = LoggerFactory.getLogger(MongoService.class);

    /** 员工集合名。 */
    public static final String EMPLOYEE_COLLECTION = "employee";

    /** 薪资明细集合名。 */
    public static final String ITEM_RECORD_COLLECTION = "item_record";

    private final MongoTemplate mongoTemplate;

    public MongoService(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** 写入一条员工记录。 */
    public Document saveMongoRecord() {
        Document employee = new Document()
                .append("tenant_id", "tenant_000001")
                .append("company_id", "company_000001")
                .append("salary_month", "2019-01")
                .append("employee_id", "employee_000001")
                .append("employee_name", "王一")
                .append("department_id", "department_000001")
                .append("department_name", "部门000001");
        Document saved = mongoTemplate.insert(employee, EMPLOYEE_COLLECTION);
        log.debug("已写入 MongoDB：{}", saved.get("_id"));
        return saved;
    }

    /** 写入一条薪资明细。 */
    public Document saveItemRecord(String tenantId, String companyId, String month) {
        Document record = new Document()
                .append("tenant_id", tenantId)
                .append("company_id", companyId)
                .append("month", month);
        return mongoTemplate.insert(record, ITEM_RECORD_COLLECTION);
    }

    /** 统计某集合的文档数，测试用。 */
    public long count(String collection) {
        return mongoTemplate.getCollection(collection).countDocuments();
    }
}
