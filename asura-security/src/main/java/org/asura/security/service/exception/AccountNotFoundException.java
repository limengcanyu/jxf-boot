package org.asura.security.service.exception;

/**
 * 用户不存在 → 404。只用于"已认证用户查询他人资料"这类场景，
 * 登录失败绝不能用它（那等于把"用户名是否存在"告诉攻击者）。
 */
public class AccountNotFoundException extends RuntimeException {

    public AccountNotFoundException(String username) {
        super("用户不存在：" + username);
    }
}