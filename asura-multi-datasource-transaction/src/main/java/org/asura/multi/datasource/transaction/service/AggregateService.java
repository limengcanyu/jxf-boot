package org.asura.multi.datasource.transaction.service;

import org.asura.multi.datasource.transaction.annotation.MultiTransactional;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 跨 MySQL 与 MongoDB 的聚合服务，本模块的核心示例。
 *
 * <p>{@link #aggregate(String, boolean)} 在一个 {@link MultiTransactional} 里同时写两个库：
 * MySQL 是一张关系表，MongoDB 是一条 JSON 明细。任何一个库写失败，两个库都要回滚——
 * 这就是切面存在的意义。
 *
 * <p>原实现把 {@code throw new Exception()} 硬编码在方法末尾，方法永远走失败分支，
 * 既没法演示"成功提交"，也没法在测试里区分两种结局。现在改成显式参数。
 */
@Service
public class AggregateService {

    private static final Logger log = LoggerFactory.getLogger(AggregateService.class);

    private final PlatformSalaryItemService platformSalaryItemService;

    private final MongoService mongoService;

    public AggregateService(PlatformSalaryItemService platformSalaryItemService, MongoService mongoService) {
        this.platformSalaryItemService = platformSalaryItemService;
        this.mongoService = mongoService;
    }

    /**
     * 同时写 MySQL 与 MongoDB。
     *
     * @param itemCode  薪资项编码
     * @param failAfter 写完两个库之后是否抛异常（用于演示回滚）
     * @throws IllegalStateException {@code failAfter=true} 时抛出，两个库都应回滚
     */
    @MultiTransactional(transactionManager = {"dataSourceTransactionManager", "mongoTransactionManager"})
    public void aggregate(String itemCode, boolean failAfter) {
        platformSalaryItemService.create(itemCode, "aggregate-" + itemCode);
        Document record = mongoService.saveItemRecord("tenant_001", "company_001", "2020-12");
        log.debug("聚合写入完成：MySQL itemCode={}，Mongo _id={}", itemCode, record.get("_id"));

        if (failAfter) {
            throw new IllegalStateException("模拟业务失败：两个库都写了，现在回滚");
        }
    }

    /**
     * 批量写 MySQL + 单条写 MongoDB，走默认的"全部管理器"配置。
     *
     * @param itemCodes 要写入的薪资项编码
     */
    @MultiTransactional(transactionManager = {"dataSourceTransactionManager", "mongoTransactionManager"})
    public void saveItemData(String... itemCodes) {
        if (itemCodes == null || itemCodes.length == 0) {
            // 空数组原来是"只往 MongoDB 写一条记录、MySQL 一行都没有"，看起来成功、数据却是半条
            throw new IllegalArgumentException("至少要传一个 itemCode");
        }
        for (String itemCode : itemCodes) {
            platformSalaryItemService.create(itemCode, "batch-" + itemCode);
        }
        mongoService.saveItemRecord("tenant_001", "company_001", "2020-12");
    }
}
