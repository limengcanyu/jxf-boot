package org.asura.modulith.structure.shared.exception;

/**
 * 用户名已被占用 → 409。
 */
public class DuplicateUsernameException extends RuntimeException {

    public DuplicateUsernameException(String username) {
        super("用户名已被占用：" + username);
    }
}
