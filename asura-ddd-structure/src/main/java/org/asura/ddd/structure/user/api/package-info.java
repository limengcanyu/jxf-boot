/**
 * 用户模块对外暴露的契约。
 * <p>
 * 订单模块只允许依赖本包里的接口，不允许直接引用 {@code user.domain} 或
 * {@code user.infrastructure}——否则改一次表结构就可能要改订单模块。
 */
package org.asura.ddd.structure.user.api;
