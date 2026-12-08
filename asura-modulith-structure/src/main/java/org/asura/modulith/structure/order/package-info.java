/**
 * 订单模块：下单、结算。
 * <p>
 * 依赖方向：order → user.api（同步校验用户），order → shared.event（发布/订阅跨模块事件）。
 * 它不知道库存模块的存在，只知道"会有一个结果事件回来"。
 */
@ApplicationModule(displayName = "订单")
package org.asura.modulith.structure.order;

import org.springframework.modulith.ApplicationModule;
