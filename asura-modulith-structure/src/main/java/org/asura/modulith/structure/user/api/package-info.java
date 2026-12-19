/**
 * 用户模块的命名接口：模块外部只能看到这个包里的类型。
 * <p>
 * 加了它，订单模块写 {@code import ...user.UserRepository} 会在架构测试里直接失败——
 * 编译期拦不住，但 CI 拦得住。
 */
@NamedInterface("user.api")
package org.asura.modulith.structure.user.api;

import org.springframework.modulith.NamedInterface;
