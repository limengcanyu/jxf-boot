package org.asura.multi.datasource.transaction.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 只操作 MySQL 的服务。
 *
 * <p>原实现手动 {@code getTransaction / commit / rollback}，绕过了 Spring 的事务抽象：
 * 一旦有人在外层再套事务，内层的 {@code commit} 会把外层事务一起提交掉。现在改用
 * {@code @Transactional}，嵌套时自动按传播行为（默认 REQUIRED）参与外层事务。
 */
@Service
public class MysqlService {

    private static final Logger log = LoggerFactory.getLogger(MysqlService.class);

    private final PlatformSalaryItemService platformSalaryItemService;

    public MysqlService(PlatformSalaryItemService platformSalaryItemService) {
        this.platformSalaryItemService = platformSalaryItemService;
    }

    /** 写一条薪资项，返回 {@code success}。 */
    @Transactional(rollbackFor = Exception.class)
    public String saveMysqlRecord(String itemCode) {
        platformSalaryItemService.create(itemCode, "mysql-" + itemCode);
        log.debug("已写入 MySQL：{}", itemCode);
        return "success";
    }
}
