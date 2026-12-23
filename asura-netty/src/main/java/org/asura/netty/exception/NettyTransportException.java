package org.asura.netty.exception;

/**
 * "消息没发出去"：连不上、写出失败。
 *
 * <p>为什么要自己包一层：Netty 的 {@code bootstrap.connect(host, port).sync()} 失败时抛的不是
 * {@code ExecutionException}，而是把 cause 原样当 unchecked 抛出
 * （连接被拒是 {@code AnnotatedConnectException}，不可达、DNS 失败又各不相同）。
 * 控制器原来只接 {@code ExecutionException}，于是"端口没人监听"这种最常见的失败落到兜底 500，
 * 调用方看到的是"服务器内部错误"——实际是下游连不上。
 */
public class NettyTransportException extends RuntimeException {

    public NettyTransportException(String message, Throwable cause) {
        super(message, cause);
    }
}
