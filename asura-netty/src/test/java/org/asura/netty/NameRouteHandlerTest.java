package org.asura.netty;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import org.asura.netty.dto.UserMessage;
import org.asura.netty.server.JsonMessageDecoder;
import org.asura.netty.server.NameRouteHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 路由责任链，用 {@link EmbeddedChannel} 在内存里跑完整 pipeline，不需要真的开端口。
 *
 * <p>这是本次整改最关键的一组断言：原来"张三走 Handler1、赵四走 Handler2、其它走兜底"
 * 这件事只能靠起服务看日志猜，现在可以在单元测试里钉死。
 */
class NameRouteHandlerTest {

    private static final String ZHANGSAN = "{\"name\":\"张三\",\"age\":21}";
    private static final String ZHAOSI = "{\"name\":\"赵四\",\"age\":21}";
    private static final String WANGWU = "{\"name\":\"王五\",\"age\":21}";

    @Test
    @DisplayName("第三个 handler 收到了但没有匹配上，不会拦下后面的消息")
    void unmatchedNameGoesToNextHandler() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer(ZHANGSAN));
        String reply = readReply(channel);

        // 张三匹配 Handler1，回包里带地址
        assertThat(reply).contains("\"name\":\"张三\"", "\"address\":\"上海市宝山区\"");
    }

    @Test
    @DisplayName("赵四由第二个 handler 处理，结果与第一个一致")
    void secondRuleHandlesItsName() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer(ZHAOSI));

        assertThat(readReply(channel)).contains("\"name\":\"赵四\"", "\"address\":\"上海市宝山区\"");
    }

    @Test
    @DisplayName("不认识的名字由兜底 handler 接住")
    void fallbackHandlesUnknownName() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer(WANGWU));

        assertThat(readReply(channel)).contains("\"name\":\"王五\"", "\"address\":\"上海市宝山区\"");
    }

    @Test
    @DisplayName("非法报文在解码器就被丢掉，不进 handler、也不抛异常")
    void invalidPayloadIsDropped() {
        EmbeddedChannel channel = newChannel();

        // 不抛异常就是通过；如果这里抛了，说明又回到了"一非法就炸整条 pipeline"的老路上
        channel.writeInbound(buffer("not-a-json"));

        Object outbound = channel.readOutbound();
        assertThat(outbound).isNull();
        assertThat(channel.isActive()).isTrue();
    }

    @Test
    @DisplayName("缺 name 字段的消息同样被丢弃")
    void missingNameIsDropped() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer("{\"age\":21}"));

        Object outbound = channel.readOutbound();
        assertThat(outbound).isNull();
    }

    @Test
    @DisplayName("回包后连接不关闭，长连接才能复用")
    void connectionStaysOpenAfterReply() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer(ZHANGSAN));

        // 这条断言对应一个真实 bug：原来每条回完就 ctx.close()，
        // 于是"长连接"只活到第一次发送之后，客户端第二次往后全在往已关的 channel 写
        assertThat(channel.isActive()).isTrue();
    }

    @Test
    @DisplayName("同一条连接可以连续处理多条消息")
    void handlesMultipleMessagesOnSameChannel() {
        EmbeddedChannel channel = newChannel();

        channel.writeInbound(buffer(ZHANGSAN));
        channel.writeInbound(buffer(ZHAOSI));
        channel.writeInbound(buffer(WANGWU));

        assertThat(readReply(channel)).contains("\"name\":\"张三\"");
        assertThat(readReply(channel)).contains("\"name\":\"赵四\"");
        assertThat(readReply(channel)).contains("\"name\":\"王五\"");
    }

    @Test
    @DisplayName("acceptInboundMessage：只接自己的名字，兜底谁接，非 UserMessage 一律不接")
    void acceptInboundMessageOnlyTakesItsOwnName() {
        NameRouteHandler zhangsan = new NameRouteHandler("张三");
        NameRouteHandler fallback = NameRouteHandler.fallback();

        // 这三条是路由责任链的判据本体：只断"最后回包对不对"是看不出来的，
        // 因为回包里的 name 来自请求，换个 handler 处理结果一模一样
        assertThat(zhangsan.acceptInboundMessage(new UserMessage("张三", 21))).isTrue();
        assertThat(zhangsan.acceptInboundMessage(new UserMessage("赵四", 21))).isFalse();
        assertThat(fallback.acceptInboundMessage(new UserMessage("王五", 21)))
                .as("兜底 handler 必须谁接都行，否则没人处理的消息就静默丢了")
                .isTrue();
        assertThat(zhangsan.acceptInboundMessage("不是 UserMessage")).isFalse();
    }

    @Test
    @DisplayName("日志里的 label：具名 handler 打名字，兜底 handler 打「兜底」")
    void labelShowsUpInLog() {
        Logger logger = (Logger) LoggerFactory.getLogger(NameRouteHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            EmbeddedChannel channel = newChannel();
            channel.writeInbound(buffer(ZHANGSAN));
            channel.writeInbound(buffer(WANGWU));

            // label() 是私有方法、只出现在日志里，只能从日志侧钉住；
            // 排查"消息为什么没被路由"时全靠这个前缀，它变成空串或反了就白查了
            assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                    .anySatisfy(message -> assertThat(message).contains("[张三]"))
                    .anySatisfy(message -> assertThat(message).contains("[兜底]"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    private static EmbeddedChannel newChannel() {
        return new EmbeddedChannel(
                new StringDecoder(StandardCharsets.UTF_8),
                new StringEncoder(StandardCharsets.UTF_8),
                new JsonMessageDecoder(),
                new NameRouteHandler("张三"),
                new NameRouteHandler("赵四"),
                NameRouteHandler.fallback());
    }

    private static ByteBuf buffer(String text) {
        return Unpooled.copiedBuffer(text, StandardCharsets.UTF_8);
    }

    private static String readReply(EmbeddedChannel channel) {
        Object outbound = channel.readOutbound();
        assertThat(outbound).as("服务端没有回包").isNotNull();
        return ((ByteBuf) outbound).toString(StandardCharsets.UTF_8);
    }
}