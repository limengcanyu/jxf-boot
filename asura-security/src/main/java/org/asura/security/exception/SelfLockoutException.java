package org.asura.security.exception;

/**
 * 管理员试图禁用自己 → 409。
 * <p>
 * 这不是"多管闲事"：管理端只有 ADMIN 能进，一旦把最后一个 ADMIN 禁掉，系统里再没有人能把它改回来，
 * 只能登录数据库手工 {@code UPDATE users SET enabled = 1}。演示里账号密码就是 admin123，
 * 点错一下就会撞上；生产里则可能是一次误操作把整个后台锁死。
 */
public class SelfLockoutException extends RuntimeException {

    public SelfLockoutException(String username) {
        super("不能禁用当前登录的账号：" + username + "，请用另一个管理员操作");
    }
}