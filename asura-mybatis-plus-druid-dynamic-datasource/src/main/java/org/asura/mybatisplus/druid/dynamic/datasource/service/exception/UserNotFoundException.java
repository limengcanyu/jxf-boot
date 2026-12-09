package org.asura.mybatisplus.druid.dynamic.datasource.service.exception;

import org.asura.mybatisplus.druid.dynamic.datasource.support.exception.ApiException;
import org.springframework.http.HttpStatus;

public class UserNotFoundException extends ApiException {

    public UserNotFoundException(Long id) {
        super(HttpStatus.NOT_FOUND, "用户不存在：" + id);
    }
}
