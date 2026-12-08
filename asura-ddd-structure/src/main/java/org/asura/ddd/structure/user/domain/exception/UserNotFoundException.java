package org.asura.ddd.structure.user.domain.exception;

import org.asura.ddd.structure.shared.exception.ResourceNotFoundException;

public class UserNotFoundException extends ResourceNotFoundException {

    public UserNotFoundException(String userId) {
        super("用户不存在：" + userId);
    }
}
