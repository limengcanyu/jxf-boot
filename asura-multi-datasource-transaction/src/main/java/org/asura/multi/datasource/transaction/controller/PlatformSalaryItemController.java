package org.asura.multi.datasource.transaction.controller;

import org.asura.multi.datasource.transaction.dao.entity.PlatformSalaryItem;
import org.asura.multi.datasource.transaction.exception.ResourceNotFoundException;
import org.asura.multi.datasource.transaction.service.AggregateService;
import org.asura.multi.datasource.transaction.service.MongoService;
import org.asura.multi.datasource.transaction.service.MysqlService;
import org.asura.multi.datasource.transaction.service.PlatformSalaryItemService;
import org.bson.Document;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 薪资项接口。
 *
 * <p>原控制器只有 {@code /addItem}、{@code /updateItem} 两个用 {@code @RequestMapping} 的方法
 * （等于什么 HTTP 方法都接受），注释里的地址还是旧端口 8080，且两个方法都必然抛异常返回 500。
 * 现在按"成功 / 回滚演示"分开，路径和参数都显式写出。
 */
@RestController
@RequestMapping("/platform-salary-item")
public class PlatformSalaryItemController {

    private final PlatformSalaryItemService platformSalaryItemService;

    private final MysqlService mysqlService;

    private final MongoService mongoService;

    private final AggregateService aggregateService;

    public PlatformSalaryItemController(PlatformSalaryItemService platformSalaryItemService,
                                        MysqlService mysqlService,
                                        MongoService mongoService,
                                        AggregateService aggregateService) {
        this.platformSalaryItemService = platformSalaryItemService;
        this.mysqlService = mysqlService;
        this.mongoService = mongoService;
        this.aggregateService = aggregateService;
    }

    /** 写入一条薪资项，正常提交。 */
    @PostMapping
    public PlatformSalaryItem create(@RequestParam String itemCode, @RequestParam String itemName) {
        return platformSalaryItemService.create(itemCode, itemName);
    }

    /** 写入一条薪资项后抛异常，用来观察事务回滚：接口返回 500，表里查不到这条记录。 */
    @PostMapping("/rollback")
    public void createAndFail(@RequestParam String itemCode, @RequestParam String itemName) {
        platformSalaryItemService.createAndFail(itemCode, itemName);
    }

    /** 按编码改名。 */
    @PostMapping("/rename")
    public void rename(@RequestParam String itemCode, @RequestParam String itemName) {
        platformSalaryItemService.rename(itemCode, itemName);
    }

    /** 改名后抛异常，用来观察更新被回滚。 */
    @PostMapping("/rename/rollback")
    public void renameAndFail(@RequestParam String itemCode, @RequestParam String itemName) {
        platformSalaryItemService.renameAndFail(itemCode, itemName);
    }

    /** 只写 MySQL。 */
    @PostMapping("/mysql")
    public String mysqlOnly(@RequestParam String itemCode) {
        return mysqlService.saveMysqlRecord(itemCode);
    }

    /** 只写 MongoDB。 */
    @PostMapping("/mongo")
    public Document mongoOnly() {
        return mongoService.saveMongoRecord();
    }

    /** 跨 MySQL + MongoDB 写，{@code failAfter=true} 时两边都回滚。 */
    @PostMapping("/aggregate")
    public Map<String, Object> aggregate(@RequestParam String itemCode,
                                        @RequestParam(defaultValue = "false") boolean failAfter) {
        // 落库值由 service 归一化，回显必须跟着走，否则响应里的编码和表里那条对不上。
        // itemCode 是 @RequestParam 必填参数，缺失时 Spring 在进方法前就 400，这里不会是 null
        String normalised = itemCode.trim();
        aggregateService.aggregate(normalised, failAfter);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("itemCode", normalised);
        body.put("committed", true);
        return body;
    }

    /**
     * 按编码查询，查不到抛 {@link ResourceNotFoundException} 让 advise 出 404 信封。
     *
     * <p>原来这里用 {@code ResponseEntity.notFound().build()}，状态码对但 **body 是空的**：
     * 同一个接口 404 是空 body、409 是 {@code {"error":...}}、415 又落到容器 {@code /error}
     * 变成另一套字段——客户端得写三套解析。抛异常走同一条出口后，所有错误都是 problem+json。</p>
     */
    @GetMapping("/{itemCode}")
    public PlatformSalaryItem get(@PathVariable String itemCode) {
        PlatformSalaryItem item = platformSalaryItemService.getByItemCode(itemCode);
        if (item == null) {
            throw new ResourceNotFoundException("薪资项不存在：" + itemCode);
        }
        return item;
    }
}
