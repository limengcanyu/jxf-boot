/**
 * 共享内核：只放跨模块事件与全局错误处理。
 * <p>
 * 声明 OPEN 是必需的：订单和库存要通过事件互相通信，事件类型就成了"两边都要看"的东西。
 * 如果事件各自放进发布方的 {@code api} 包，order 依赖 inventory.api、inventory 依赖 order.api，
 * 就形成模块环，{@code ApplicationModules.verify()} 会直接失败。
 * <p>
 * 代价是这个包对所有人敞开，所以要守住纪律：这里只允许出现事件记录、共享的异常与错误处理，
 * 不放业务逻辑、不放工具类——否则它会变成什么都往里塞的垃圾桶。
 */
@ApplicationModule(type = ApplicationModule.Type.OPEN)
package org.asura.modulith.structure.shared;

import org.springframework.modulith.ApplicationModule;
