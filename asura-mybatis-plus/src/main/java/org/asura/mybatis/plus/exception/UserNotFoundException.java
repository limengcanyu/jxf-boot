package org.asura.mybatis.plus.exception;

import org.asura.mybatis.plus.exception.ResourceNotFoundException;

public class UserNotFoundException extends ResourceNotFoundException {

    public UserNotFoundException(Long id) {
        super("用户不存在：" + id);
    }
}
