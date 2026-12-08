package org.asura.modulith.structure.user;

/**
 * 用户记录。
 *
 * @param id          主键
 * @param username    登录名
 * @param displayName 显示名
 */
public record UserAccount(long id, String username, String displayName) {
}
