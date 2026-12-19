package org.asura.modulith.structure.shared.exception;

/**
 * 用户不存在 → 404。
 */
public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(long userId) {
        super("用户不存在：" + userId);
    }
}
