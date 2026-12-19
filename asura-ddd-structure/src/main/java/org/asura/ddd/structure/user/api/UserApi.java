package org.asura.ddd.structure.user.api;

/**
 * 用户模块的同步查询能力。
 * <p>
 * 只暴露"存在性 / 可用性"这类标量结论，不返回 {@code User} 聚合：
 * 一旦把聚合交给别的模块，对方就会开始调它的领域方法，边界名存实亡。
 */
public interface UserApi {

    /**
     * 校验用户存在且账号可用（未被禁用）。
     *
     * @param userId 用户 ID
     * @throws org.asura.ddd.structure.user.domain.exception.UserNotFoundException 用户不存在或已禁用
     */
    void requireActive(String userId);
}
