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
            compensate(user, e);
            throw e;
        }
    }

    /**
     * 补偿用户计数。
     *
     * <p>补偿自己也会失败（用户库连不上、行被删）。那时代码里不能再让它冒出去：冒出去就把
     * “订单为什么没建成”换成了“补偿为什么失败”，调用方拿到的错误和真实原因无关。
     * 这里把补偿异常挂到原异常的 suppressed 上，原始异常继续抛出。
     */
    private void compensate(User user, RuntimeException failure) {
        try {
            if (!userService.decrementOrderCount(user.id())) {
                // 补偿执行了却一行也没改：用户行在两次调用之间被删掉了。
                // 这里同样不能抛（会盖掉原始失败原因），但账已经不平，必须留下可追踪的记录
                log.warn("补偿用户 {} 的下单计数时未命中任何行（用户可能已被删除），需要人工核对",
                        user.username());
            }
        } catch (RuntimeException compensationFailure) {
            failure.addSuppressed(compensationFailure);
            log.error("补偿用户 {} 的下单计数失败，需要人工或重试队列介入", user.username(),
                    compensationFailure);
        }
    }
}
