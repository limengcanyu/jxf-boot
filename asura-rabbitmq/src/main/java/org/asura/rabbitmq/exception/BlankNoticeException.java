package org.asura.rabbitmq.exception;

/**
 * 广播内容为空。
 *
 * <p>实测 {@code POST /api/notices?message=} 与 {@code message=%20%20} 都返回 202，空串照样被投进
 * 邮件与推送两个队列：消费端收到空内容、日志里一行"邮件通知: "，而调用方以为自己发了一条通知。
 * 空广播没有业务含义，应当按请求不合法拒掉。</p>
 */
public class BlankNoticeException extends RuntimeException {

    public BlankNoticeException() {
        super("message: 广播内容不能为空");
    }
}
