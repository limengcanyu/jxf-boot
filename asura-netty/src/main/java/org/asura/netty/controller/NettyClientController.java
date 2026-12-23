package org.asura.netty.controller;

import lombok.extern.slf4j.Slf4j;
import org.asura.netty.client.NettyClientConnection;
import org.asura.netty.dto.SendResult;
import org.asura.netty.dto.UserMessage;
import org.asura.netty.exception.NettyTransportException;
import org.asura.netty.utils.JsonUtils;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * 触发一次"发消息 + 等回包"。
 *
 * <p>两个接口唯一的差别是连接怎么来：{@code /netty/send} 每次新建（连完就关），
 * {@code /netty/send/persistent} 复用长连接。
 *
 * <p>回答的是"服务端到底回了什么"，不是"我把消息交出去了"。原来的接口
 * 无条件返回 `"发送消息成功"`，实测长连接第二次起一条消息都没发出去，接口照样是成功的。
 *
 * <p>{@code name} 改成显式参数：原来从三个名字里随机挑一个，同一个接口调两次结果不同，
 * 想验证"张三走 Handler1、赵四走 Handler2"根本没法做。
 */
@Slf4j
@RestController
@RequestMapping("/netty")
public class NettyClientController {

    private static final int DEFAULT_AGE = 21;

    private final NettyClientConnection connection;

    public NettyClientController(NettyClientConnection connection) {
        this.connection = connection;
    }

    /** 临时连接：建立 → 发送 → 等回包 → 关闭。 */
    @GetMapping("/send")
    public SendResult sendTemporary(@RequestParam(defaultValue = "张三") String name) {
        return send("temporary", name, false);
    }

    /** 长连接：复用启动时建立的那条连接，断了自动重连一次。 */
    @GetMapping("/send/persistent")
    public SendResult sendPersistent(@RequestParam(defaultValue = "张三") String name) {
        return send("persistent", name, true);
    }

    private SendResult send(String mode, String name, boolean persistent) {
        String request = JsonUtils.toJson(new UserMessage(name, DEFAULT_AGE));
        try {
            String reply = persistent
                    ? connection.sendPersistent(request)
                    : connection.sendTemporary(request);
            log.info("[{}] {} 收到回包：{}", mode, name, reply);
            return new SendResult(mode, name, reply);
        } catch (TimeoutException e) {
            // 3 秒没回包：多半是路由没匹配上、消息被丢弃了
            throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,
                    "服务端 3 秒内没有回包，检查 netty 日志里这条消息是否被路由到", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "发送被中断", e);
        } catch (NettyTransportException e) {
            // 连不上 / 写出失败：这类是"下游不可用"，502 而不是 500
            String cause = e.getCause() == null ? e.getMessage() : e.getCause().getMessage();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "发送失败：" + cause, e);
        } catch (ExecutionException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "发送失败：" + e.getCause().getMessage(), e);
        }
    }
}