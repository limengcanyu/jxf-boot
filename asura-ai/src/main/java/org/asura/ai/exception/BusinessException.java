package org.asura.ai.exception;

/**
 * 业务规则拒绝（用户名已存在、旧密码不正确、分页越界……）。
 *
 * <p>和「服务自己出错」分开：只有这一类才把 message 原样回给前端并给 400；
 * NPE、数据库连不上、模型返回空内容这些属于服务端故障，一律 500 + 通用文案，不泄漏内部细节。
 * 之前所有 {@link RuntimeException} 都被映射成 400，等于把故障算在调用方头上。
 */
public class BusinessException extends RuntimeException {

    public BusinessException(String message) {
        super(message);
    }
}
