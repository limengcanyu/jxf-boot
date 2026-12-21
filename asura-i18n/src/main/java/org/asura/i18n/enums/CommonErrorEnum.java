package org.asura.i18n.enums;

/**
 * 通用错误枚举。
 *
 * <p>每个常量自己带 HTTP 状态码（见 {@link I18nEnum#httpStatus()}）。原先只有文案、没有状态，
 * 结果 {@code new BusinessException(CommonErrorEnum.PARAM_ERROR)} 走的是"默认 500"，
 * 参数格式错误被报成服务端故障——实测 {@code GET /enum-exception} 就是 500。</p>
 */
public enum CommonErrorEnum implements I18nEnum {
    /** 系统故障：唯一该返回 500 的一类。 */
    SYSTEM_ERROR("enum.error.system", 500),
    /** 请求参数错：责任在调用方，400。 */
    PARAM_ERROR("enum.error.param", 400),
    /** 路径不存在：改 URL，404。 */
    PATH_NOT_FOUND("enum.error.path-not-found", 404),
    /** 请求方法不支持：改方法，405。 */
    METHOD_NOT_ALLOWED("enum.error.method", 405),
    /** Content-Type 不支持：改请求头，415。 */
    UNSUPPORTED_MEDIA_TYPE("enum.error.media-type", 415);

    private final String messageCode;

    private final int httpStatus;

    CommonErrorEnum(String messageCode, int httpStatus) {
        this.messageCode = messageCode;
        this.httpStatus = httpStatus;
    }

    @Override
    public String getMessageCode() {
        return messageCode;
    }

    @Override
    public int httpStatus() {
        return httpStatus;
    }
}

