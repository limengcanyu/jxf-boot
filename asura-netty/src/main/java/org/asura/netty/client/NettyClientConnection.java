package org.asura.netty.client;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.Channel;
import lombok.extern.slf4j.Slf4j;
import org.asura.netty.exception.NettyTransportException;
import org.asura.netty.properties.NettyProperties;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 客户端连接管理：一个可复用的长连接 + 一个"用完就关"的临时连接。
 *
 * <p>合并了原来的 {@code NettyClientBootstrap}（启动时连一次，static 存 channel）和
 * {@code NettyClientUtilsService}（每次 new 一个连接）。原实现有三个问题：
 *
 * <ol>
 *   <li>服务端处理完一条消息就关连接，长连接只活到第一次发送之后。
 *       再发就是往一个已关闭的 channel 写，future 失败但没人看——接口照样返回"发送消息成功"。
 *       实测连打 5 次 {@code /sendMessage2}，服务端一条都没收到，接口 5 次全绿。</li>
 *   <li>{@code closeChannel} 里调 {@code ch.closeFuture().sync()}，那是"等别人关连接"，
 *       不是"我来关"。对端不关就永久挂住，而且这个方法自己从不调用 {@code close()}。</li>
 *   <li>配置被忽略：连的是硬编码的 {@code HOST}/{@code PORT} 常量。</li>
 * </ol>
 *
 * <p>现在的语义：发送就是"发出去并等回包"，超时或连接断开都抛异常，不再假成功。
 */
@Slf4j
@Order(2) // 服务端先起来
@Component
public class NettyClientConnection implements CommandLineRunner {

    private static final long REPLY_TIMEOUT_SECONDS = 3;

    private final Bootstrap bootstrap;
    private final NettyProperties properties;

    private volatile Channel channel;

    public NettyClientConnection(Bootstrap bootstrap, NettyProperties properties) {
        this.bootstrap = bootstrap;
        this.properties = properties;
    }

    @Override
    public synchronized void run(String... args) throws Exception {
        // 启动时先连一次，演示"长连接"的建立时机；连不上不让整个应用起不来，等真正发送时再重试
        try {
            ensureConnected();
        } catch (Exception e) {
            log.warn("启动时连接服务端失败，将在第一次发送时重试：{}:{}",
                    properties.client().host(), properties.client().port(), e);
        }
    }

    /**
     * 用长连接发一条消息并等回包。连接断了会自动重连一次。
     */
    public synchronized String sendPersistent(String json)
            throws InterruptedException, ExecutionException, TimeoutException {
        try {
            return exchange(ensureConnected(), json);
        } catch (RuntimeException | ExecutionException e) {
            // 典型场景：上次发送时对端已经关了连接，channel 看起来还是 active，
            // 真正写的时候才失败。重连一次，别把失败藏在"发送成功"后面。
            log.info("长连接发送失败，重连后重试一次：{}", e.toString());
            closeQuietly();
            return exchange(ensureConnected(), json);
        }
    }

    /**
     * 每次新建一个连接，发完就关。
     */
    public synchronized String sendTemporary(String json)
            throws InterruptedException, ExecutionException, TimeoutException {
        Channel temporary = connect();
        try {
            return exchange(temporary, json);
        } finally {
            temporary.close().awaitUninterruptibly(1, TimeUnit.SECONDS);
        }
    }

    private String exchange(Channel target, String json)
            throws InterruptedException, ExecutionException, TimeoutException {
        CompletableFuture<String> reply = new CompletableFuture<>();
        target.attr(NettyClientHandler.PENDING_REPLY).set(reply);
        // 协议是"一条 JSON 一行"，换行就是帧边界。调用方传进来的 JSON 若是格式化的（带 \n），
        // 不清洗就会被对端切成好几帧、每帧都解析失败——所以在这里统一压成单行。
        // JSON 字符串内部不能出现裸换行（必须是 \n 转义），所以替换不影响语义。
        String payload = json.replace('\r', ' ').replace('\n', ' ');
        // 写失败（缓冲区满、连接已断）在这里就能看到，不用等超时。
        // sync() 失败时抛的是 cause 本身（unchecked），统一包成 NettyTransportException，
        // 上层才能稳定判"没发出去 → 502"，而不是落进兜底 500。
        try {
            target.writeAndFlush(payload).sync();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            // 注意这里必须是 Exception 而不是 RuntimeException：Netty 的 Promise.sync() 失败时走
            // PlatformDependent.throwException(cause)（泛型 sneaky throw），抛出来的可能是
            // 静态类型上根本不存在的受检异常 —— 连接被拒就是 java.net.ConnectException（IOException）。
            // 只接 RuntimeException 会漏掉最常见的那一种，最后落到兜底 500。
            throw new NettyTransportException("消息写出失败", e);
        }
        return reply.get(REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private Channel ensureConnected() throws InterruptedException {
        Channel current = channel;
        if (current != null && current.isActive()) {
            return current;
        }
        // 这里不用再 synchronized：唯一的调用方 sendPersistent 本身是 synchronized，
        // 进到这里时已经持有 this。原来那层双检锁的第二重判断在单线程下永远为真
        // （进锁后没人能把 channel 换掉），是纯粹的不可达分支。
        channel = connect();
        log.info("已连接服务端 {}", channel.remoteAddress());
        return channel;
    }

    private Channel connect() throws InterruptedException {
        String host = properties.client().host();
        int port = properties.client().port();
        try {
            return bootstrap.connect(host, port).sync().channel();
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            // Netty 用 PlatformDependent.throwException 做 sneaky throw：连接被拒抛的是
            // java.net.ConnectException，静态类型上属于受检异常，编译器不要求处理、运行期却会冒出来。
            // 所以这里必须接 Exception —— 只接 RuntimeException 时"端口没人监听"会漏到兜底 500。
            throw new NettyTransportException("连接 " + host + ":" + port + " 失败", e);
        }
    }

    private void closeQuietly() {
        Channel current = channel;
        if (current != null) {
            current.close();
            channel = null;
        }
    }
}