package org.asura.sse.service.exception;

/**
 * 没有这个 clientId 的活跃连接。
 * <p>
 * 注意语义：连接不存在不等于出错——客户端早就断开了。API 返回 404 是告诉调用方"没人收这条消息"，
 * 调用方该决定是丢弃还是落库等下次连上再补。
 */
public class ClientNotFoundException extends RuntimeException {

    public ClientNotFoundException(String clientId) {
        super("没有活跃连接的客户端：" + clientId);
    }
}