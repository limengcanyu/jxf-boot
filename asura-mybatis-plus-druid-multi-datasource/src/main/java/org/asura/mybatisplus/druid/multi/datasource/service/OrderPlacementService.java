package org.asura.mybatisplus.druid.multi.datasource.service;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.domain.User;
import org.asura.mybatisplus.druid.multi.datasource.service.dto.CreateOrderCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 跨库下单编排。这里<b>不能</b>加 {@code @Transactional}：
 * 一个 Spring 事务只绑定一个连接，覆盖不了第二个库，加了只会产生“以为会回滚、实际不会”的假象。
 *
 * <p>做法是把跨库写拆成两个本地事务，失败时用补偿把前一步撤销（Saga 的最小形态）。
 * 补偿本身也可能失败，生产环境要落一张本地消息表/重试队列，示例里只做同步补偿。
 */
@Service
public class OrderPlacementService {

    private static final Logger log = LoggerFactory.getLogger(OrderPlacementService.class);

    private final UserService userService;

    private final CompanyService companyService;

    private final OrderService orderService;

    public OrderPlacementService(UserService userService, CompanyService companyService,
                                 OrderService orderService) {
        this.userService = userService;
        this.companyService = companyService;
        this.orderService = orderService;
    }

    public Order place(CreateOrderCommand command) {
        // 1. 两个只读校验，分别落在用户库和公司库
        User user = userService.require(command.userId());
        Company company = companyService.require(command.companyId());
        log.debug("下单校验通过：user={}, company={}", user.username(), company.code());

        // 2. 用户库先提交（独立事务）
        userService.incrementOrderCount(user.id());

        // 3. 订单库再提交；失败则把第 2 步补回去
        try {
            return orderService.create(command);
        } catch (RuntimeException e) {
            log.warn("订单写入失败，回滚用户 {} 的下单计数：{}", user.username(), e.getMessage());
            userService.decrementOrderCount(user.id());
            throw e;
        }
    }
}
