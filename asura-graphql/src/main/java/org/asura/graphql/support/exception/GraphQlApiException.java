package org.asura.graphql.support.exception;

/**
 * 业务异常基类，携带一个稳定的错误码。
 *
 * <p>错误码会进 GraphQL 响应的 {@code errors[0].extensions.code}：
 * 消息是给人看的、可能改，错误码是给程序判断的、不能随便改。
 */
public abstract class GraphQlApiException extends RuntimeException {

    private final String code;

    protected GraphQlApiException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
