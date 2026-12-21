package org.asura.ddd.structure.user.domain.exception;

import org.asura.ddd.structure.shared.exception.ConflictException;

public class DuplicateAccountException extends ConflictException {

    public DuplicateAccountException(String field, String value) {
        super("该" + field + "已被占用：" + value);
    }

    @Override
    public String title() {
        return "资源已存在";
    }
}
