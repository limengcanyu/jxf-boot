package org.asura.netty.server;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.LineBasedFrameDecoder;
import io.netty.handler.codec.string.LineEncoder;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 服务端 pipeline 的顺序就是路由优先级：字符串编解码 → JSON 解码 → 张三 → 赵四 → 兜底。
 * 顺序错一位，"张三的消息被兜底接走"这种事光看接口返回值是发现不了的（回包照样有地址）。
 *
 * <p>不能把 {@code ChannelInitializer} 直接交给 {@code EmbeddedChannel} 构造器：
 * 那条路要 channel 真是 {@code SocketChannel}，{@code initChannel} 跑不到，
 * pipeline 里只剩 tail，断言会得到空列表。这里直接调 {@code initChannel}。
 */
@DisplayName("NettyServerInitializer：服务端 pipeline 与路由优先级")
class NettyServerInitializerTest {

    @Test
    @DisplayName("八个 handler 按 切帧 → 编解码 → 回包换行 → JSON 解码 → 两条具名路由 → 兜底 注册")
    void registersHandlersInOrder() {
        EmbeddedChannel channel = serverPipeline();

        assertThat(handlerTypes(channel.pipeline())).containsExactly(
                LineBasedFrameDecoder.class, StringDecoder.class, StringEncoder.class, LineEncoder.class,
                JsonMessageDecoder.class, NameRouteHandler.class, NameRouteHandler.class, NameRouteHandler.class);
    }

    @Test
    @DisplayName("按 initializer 组出来的链能真的回包：没匹配到的名字走兜底，也回地址")
    void pipelineRepliesThroughFallback() {
        EmbeddedChannel channel = serverPipeline();

        channel.writeInbound(frame("{\"name\":\"王五\",\"age\":21}"));

        assertThat(readReply(channel)).contains("\"name\":\"王五\"", "上海市宝山区");
    }

    @Test
    @DisplayName("两条具名路由各自生效：张三、赵四的消息由各自的 handler 回")
    void namedRoutesWork() {
        EmbeddedChannel channel = serverPipeline();

        channel.writeInbound(frame("{\"name\":\"张三\",\"age\":21}"));
        channel.writeInbound(frame("{\"name\":\"赵四\",\"age\":21}"));

        assertThat(readReply(channel)).contains("\"name\":\"张三\"");
        assertThat(readReply(channel)).contains("\"name\":\"赵四\"");
    }

    @Test
    @DisplayName("粘包：一次读到两条 JSON 必须各回一条，不能只处理第一条")
    void twoMessagesInOneReadBothGetReplies() {
        EmbeddedChannel channel = serverPipeline();
        String payload = "{\"name\":\"张三\",\"age\":21}\n{\"name\":\"赵四\",\"age\":21}\n";

        channel.writeInbound(Unpooled.copiedBuffer(payload, StandardCharsets.UTF_8));

        // 修之前这里只有一条：Jackson 默认允许"解析完第一个对象就忽略后面的内容"，
        // 第二条消息既没回包、也没日志，看起来像客户端没发
        assertThat(readReply(channel)).contains("\"name\":\"张三\"");
        assertThat(readReply(channel)).contains("\"name\":\"赵四\"");
    }

    @Test
    @DisplayName("拆包：一条 JSON 分两次到，也要拼成一帧再处理")
    void splitMessageIsReassembled() {
        EmbeddedChannel channel = serverPipeline();
        String json = "{\"name\":\"张三\",\"age\":21}";

        channel.writeInbound(Unpooled.copiedBuffer(json.substring(0, 10), StandardCharsets.UTF_8));
        // 还没见到换行，帧解码器应当把这段留在缓冲区，一条回包都不该有
        assertThat((Object) channel.readOutbound()).isNull();

        channel.writeInbound(Unpooled.copiedBuffer(json.substring(10) + "\n", StandardCharsets.UTF_8));
        assertThat(readReply(channel)).contains("\"name\":\"张三\"");
    }

    private static ByteBuf frame(String json) {
        return Unpooled.copiedBuffer(json + "\n", StandardCharsets.UTF_8);
    }

    private static EmbeddedChannel serverPipeline() {
        EmbeddedChannel channel = new EmbeddedChannel();
        SocketChannel socket = mock(SocketChannel.class);
        when(socket.pipeline()).thenReturn(channel.pipeline());
        new NettyServerInitializer().initChannel(socket);
        return channel;
    }

    /** 出站被 LineEncoder + StringEncoder 编成 ByteBuf（带行尾），读回来要自己解成字符串 */
    private static String readReply(EmbeddedChannel channel) {
        Object outbound = channel.readOutbound();
        assertThat(outbound).as("服务端没有回包").isNotNull();
        return ((ByteBuf) outbound).toString(StandardCharsets.UTF_8);
    }

    private static List<Class<?>> handlerTypes(ChannelPipeline pipeline) {
        List<Class<?>> types = new ArrayList<>();
        for (String name : pipeline.names()) {
            if (pipeline.get(name) != null) {
                types.add(pipeline.get(name).getClass());
            }
        }
        return types;
    }

}