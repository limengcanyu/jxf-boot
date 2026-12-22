package org.asura.netty;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * TCP 帧边界：粘包与拆包。
 *
 * <p>这两个场景用应用自己的客户端是测不出来的——客户端一问一答、写完就等回包，
 * 天然不会把两条消息挤进同一个 TCP 段。所以这里用裸 {@link Socket} 主动构造：
 * 一次 {@code write} 两条、或把一条切成两段中间隔一下，看服务端能不能正确切成两条独立的业务消息。
 *
 * <p>修复前的实测结果（同一份代码、同一个端口）：一次写两条 → <b>只回一条</b>，
 * 第二条被 Jackson 静默丢弃（{@code FAIL_ON_TRAILING_TOKENS} 默认 false，连日志都没有）；
 * 一条拆两段 → <b>没有正常回包</b>，两段各自解析失败各记一条 warn，消息凭空消失。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "netty.server.port=19025",
                "netty.client.port=19025"
        })
@DisplayName("NettyFramingIT：粘包 / 拆包")
class NettyFramingIT {

    private static final String ZHANG = "{\"name\":\"张三\",\"age\":21}";
    private static final String ZHAO = "{\"name\":\"赵四\",\"age\":21}";
    private static final int PORT = 19025;
    private static final int READ_TIMEOUT_MILLIS = 2000;

    @Test
    @DisplayName("单条消息按行结束，正常拿到一条回包")
    void singleMessageGetsOneReply() throws IOException {
        try (Socket socket = connect()) {
            write(socket, ZHANG + "\n");

            assertThat(readLine(socket)).contains("\"name\":\"张三\"", "上海市宝山区");
        }
    }

    @Test
    @DisplayName("粘包：一次写两条，必须回两条")
    void gluedMessagesBothAnswered() throws IOException {
        try (Socket socket = connect()) {
            write(socket, ZHANG + "\n" + ZHAO + "\n");

            List<String> replies = readLines(socket, 2);
            assertThat(replies).hasSize(2);
            assertThat(replies.get(0)).contains("\"name\":\"张三\"");
            assertThat(replies.get(1)).contains("\"name\":\"赵四\"");
        }
    }

    @Test
    @DisplayName("拆包：一条消息分两段写，仍能拼成一条回包")
    void splitMessageStillAnswered() throws IOException {
        try (Socket socket = connect()) {
            // 切在 name 的值中间：前半段是语法不完整的 JSON
            write(socket, ZHANG.substring(0, 12));
            sleep();
            write(socket, ZHANG.substring(12) + "\n");

            assertThat(readLine(socket)).contains("\"name\":\"张三\"", "上海市宝山区");
        }
    }

    private static Socket connect() throws IOException {
        Socket socket = new Socket("127.0.0.1", PORT);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        return socket;
    }

    private static void write(Socket socket, String text) throws IOException {
        OutputStream out = socket.getOutputStream();
        out.write(text.getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** 读到行尾为止；超时说明没有完整回包，直接失败而不是把半截当结果 */
    private static String readLine(Socket socket) throws IOException {
        InputStream in = socket.getInputStream();
        // 必须按字节累积最后整体解码：逐字节 (char) 强转会劈开 UTF-8 多字节序列，
        // 回包里"张三"会变成 "å¼ ä¸"
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int b = in.read();
            if (b < 0) {
                throw new AssertionError("连接被关闭，只收到：" + line.toString(StandardCharsets.UTF_8));
            }
            if (b == '\n') {
                return line.toString(StandardCharsets.UTF_8);
            }
            line.write(b);
        }
    }

    private static List<String> readLines(Socket socket, int count) throws IOException {
        List<String> lines = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            lines.add(readLine(socket));
        }
        return lines;
    }

    private static void sleep() {
        try {
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}