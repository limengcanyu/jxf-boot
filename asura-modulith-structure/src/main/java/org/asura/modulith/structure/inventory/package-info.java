/**
 * 库存模块：监听下单事件，扣减库存并回发结果事件。
 * <p>
 * 它<b>不依赖</b>订单模块（连 api 包都不依赖），只认识 {@code shared.event} 里的两个事件。
 * 这意味着订单模块的内部结构怎么改都不会波及它。
 */
@ApplicationModule(displayName = "库存")
package org.asura.modulith.structure.inventory;

import org.springframework.modulith.ApplicationModule;
