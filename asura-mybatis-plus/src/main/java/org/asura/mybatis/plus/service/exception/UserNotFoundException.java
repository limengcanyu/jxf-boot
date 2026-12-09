package org.asura.mybatis.plus.service.exception;

import org.asura.mybatis.plus.support.exception.ResourceNotFoundException;

public class UserNotFoundException extends ResourceNotFoundException {

    public UserNotFoundException(Long id) {
        super("用户不存在：" + id);
    }
}
