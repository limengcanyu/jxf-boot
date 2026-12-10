package org.asura.netty.server;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import lombok.extern.slf4j.Slf4j;
import org.asura.netty.dto.UserMessage;
import org.asura.netty.utils.JsonUtils;

/**
 * 按 {@code name} 字段决定处理还是交给下一个 handler。
 *
 * <p>原来这里是三个几乎一样的类（{@code NettyServerHandler1/2/3}，每个 60 行），
 * 差别只有 {@code acceptInboundMessage} 里比的那个名字。合并成一个类之后，
 * 路由规则在 {@link NettyServerInitializer} 里一眼就能看完：
 * 一条 {@code NameRouteHandler("张三")} 加一条 {@code NameRouteHandler("赵四")}，最后一条兜底。
 *
 * <p>另一个改动：原来 {@code acceptInboundMessage} 里直接
 * {@code JsonUtils.json2Object((String) msg, Map.class)}，报文不合法就抛异常，
 * 而且三个 handler 会把同一条报文各解析一遍。现在解析前移到一个
 * {@link JsonMessageDecoder}，处理链上只出现 {@link UserMessage}。
 */
@Slf4j
public class NameRouteHandler extends SimpleChannelInboundHandler<UserMessage> {

    /** 服务端回填的地址，纯示例数据。 */
    static final String REPLY_ADDRESS = "上海市宝山区";

    private final String expectedName;

    public NameRouteHandler(String expectedName) {
        this.expectedName = expectedName;
    }

    private NameRouteHandler() {
        this.expectedName = null;
    }

    /** 兜底 handler：谁来都处理，通常放在链尾。 */
    public static NameRouteHandler fallback() {
        return new NameRouteHandler();
    }

    @Override
    public boolean acceptInboundMessage(Object msg) {
        if (!(msg instanceof UserMessage user)) {
            return false;
        }
        boolean accepted = expectedName == null || expectedName.equals(user.name());
        log.debug("[{}] 判断 name={} → {}", label(), user.name(), accepted ? "处理" : "交给下一个");
        return accepted;
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, UserMessage msg) {
        log.info("[{}] 处理 {} 的消息，来自 {}", label(), msg.name(), ctx.channel().remoteAddress());

        // 示例协议：一条请求一条应答，但连接不在这里关。
        // 原来的实现每条回完就 ctx.close()，于是"长连接"只活到第一次发送之后，
        // 客户端第二次往后全在往已关闭的 channel 写。
        // 关连接的时机交给发起方：临时连接的客户端自己关，长连接就保持。
        ctx.writeAndFlush(JsonUtils.toJson(msg.withAddress(REPLY_ADDRESS)))
                .addListener(future -> {
                    if (!future.isSuccess()) {
                        log.warn("[{}] 回写失败，关闭连接：{}", label(), msg.name(), future.cause());
                        ctx.close();
                    }
                });
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        // 原来这里 cause.printStackTrace()，日志里只有一坨堆栈、没有上下文。
        // 顺带一提：stdout 打印在生产环境通常会被丢掉，等于异常完全不可见。
        log.warn("[{}] 连接异常，关闭 {}", label(), ctx.channel().remoteAddress(), cause);
        ctx.close();
    }

    private String label() {
        return expectedName == null ? "兜底" : expectedName;
    }
}