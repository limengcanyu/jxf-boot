package org.asura.security.service;

import java.util.List;

/**
 * 对外展示用的账号快照。服务层不把持久化对象直接交给控制器，
 * 是为了让"哪些字段可以出去"在这一层就被决定，而不是靠控制器自觉。
 *
 * @param username 用户名
 * @param email    邮箱
 * @param fullName 全名
 * @param enabled  是否启用
 * @param roles    角色名（形如 ROLE_USER）
 */
public record AccountSnapshot(String username, String email, String fullName, boolean enabled, List<String> roles) {
}