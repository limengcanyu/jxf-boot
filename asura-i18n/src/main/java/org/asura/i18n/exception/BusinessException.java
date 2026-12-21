package org.asura.i18n.exception;

import org.asura.i18n.enums.I18nEnum;

/**
 * 业务异常。
 *
 * <p>构造函数原来只接受 {@code CommonErrorEnum}，而字段类型是 {@code I18nEnum}——
 * 想用本模块其他的枚举（比如业务状态）抛异常就编译不过。现在统一成 {@code I18nEnum}。
 *
 * <p>只给枚举时，业务码取自 {@link I18nEnum#httpStatus()}，不再固定 500。
 * 固定 500 的后果是实测出来的：{@code new BusinessException(CommonErrorEnum.PARAM_ERROR)}
 * （参数格式错误，语义上是 400）返回 HTTP 500，调用方会当成服务端故障重试。
 */
public class BusinessException extends RuntimeException {

    private final int code;

    private final transient I18nEnum errorEnum;

    public BusinessException(I18nEnum errorEnum) {
        this(errorEnum.httpStatus(), errorEnum);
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