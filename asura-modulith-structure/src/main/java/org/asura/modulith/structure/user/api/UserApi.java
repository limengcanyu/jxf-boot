package org.asura.modulith.structure.user.api;

/**
 * 用户模块对外提供的同步能力。
 * <p>
 * 只返回"是/否/标识"这类基础类型，不返回 user 模块的实体或视图：
 * 一旦跨模块传递模型，对方的表结构就成了你的公开 API。
 */
public interface UserApi {

    /**
     * 校验用户存在，不存在时抛 {@code UserNotFoundException}。
     *
     * @param userId 用户 ID
     */
    void requireExists(long userId);
}
