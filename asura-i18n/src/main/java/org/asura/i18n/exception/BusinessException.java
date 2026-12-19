package org.asura.i18n.exception;

import org.asura.i18n.enums.I18nEnum;

/**
 * 业务异常。
 *
 * <p>构造函数原来只接受 {@code CommonErrorEnum}，而字段类型是 {@code I18nEnum}——
 * 想用本模块其他的枚举（比如业务状态）抛异常就编译不过。现在统一成 {@code I18nEnum}。
 */
public class BusinessException extends RuntimeException {

    private static final int DEFAULT_CODE = 500;

    private final int code;

    private final transient I18nEnum errorEnum;

    public BusinessException(I18nEnum errorEnum) {
        this(DEFAULT_CODE, errorEnum);
    }

    public BusinessException(int code, I18nEnum errorEnum) {
        super(errorEnum.getDesc());
        this.code = code;
        this.errorEnum = errorEnum;
    }

    public int getCode() {
        return code;
    }

    public I18nEnum getErrorEnum() {
        return errorEnum;
    }

}