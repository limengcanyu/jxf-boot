package org.asura.sse;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 服务端推送示例（SSE）：订单状态一变更，所有订阅了 {@code orders} 频道的页面立即收到。
 * <p>
 * 端口 8103。重点是三件容易被忽略的事：心跳（防中间层掐连接）、发送失败即注销（防死连接堆积）、
 * {@code Last-Event-ID} 断线补发。
 */
@SpringBootApplication
public class AsuraSseApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraSseApplication.class, args);
    }
}