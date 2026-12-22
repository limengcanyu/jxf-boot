package org.asura.ddd.structure.shared.exception;

/** 调用方传入了不合法的东西，对应 400。 */
public class BadRequestException extends DomainException {

    public BadRequestException(String message) {
        super(message);
    }

    @Override
    public String title() {
        return "请求不合法";
    }
}
