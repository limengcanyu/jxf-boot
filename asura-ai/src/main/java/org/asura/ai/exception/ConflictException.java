package org.asura.ai.exception;

/**
 * 唯一键冲突：用户名、邮箱这类"全局只能有一个"的值已经被占用。
 *
 * <p>与 {@link BusinessException}（400）分开的理由是状态码语义：请求本身是合法的，
 * 只是与已有资源撞了，客户端该提示"换个用户名"而不是"检查你的输入格式"。
 * 前端按 {@code status} 分档，400 和 409 会走到不同的提示路径。
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
