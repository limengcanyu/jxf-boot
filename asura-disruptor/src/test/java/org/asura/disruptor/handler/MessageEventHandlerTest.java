package org.asura.disruptor.handler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import org.asura.disruptor.event.MessageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 消费者把 {@code trace} 级别的逐条日志包在 {@code isTraceEnabled()} 里。
 *
 * <p>这条日志在生产上默认是关的，所以它在不在、判断写没写对，正常跑一次永远看不出来。
 * 这里显式把 logger 调到 TRACE 再调一次，同时验证"关掉时一条都不打"——批量消费时
 * 每条消息拼一次字符串的参数开销就是这么省下来的。
 */
@ExtendWith(OutputCaptureExtension.class)
class MessageEventHandlerTest {

    @Test
    @DisplayName("trace 打开时打印 sequence 与 endOfBatch")
    void traceLogsWhenEnabled(CapturedOutput output) {
        MessageProcessor processor = new MessageProcessor();
        MessageEventHandler handler = new MessageEventHandler(processor);
        MessageEvent event = new MessageEvent();
        event.setId(42L);
        event.setType("order");

        withLevel(Level.TRACE, () -> handler.onEvent(event, 7, true));

        // 只断言 handler 自己这条：MessageProcessor 的 debug 日志属于另一个 logger，
        // 纯单测里没有 Spring 上下文，application.yaml 的 logging.level 不会生效（根默认 INFO）。
        assertThat(output).contains("处理 sequence=7 endOfBatch=true");
        assertThat(processor.processedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("trace 关闭时不打这条日志")
    void noTraceLogWhenDisabled(CapturedOutput output) {
        MessageProcessor processor = new MessageProcessor();
        MessageEventHandler handler = new MessageEventHandler(processor);
        MessageEvent event = new MessageEvent();
        event.setId(43L);
        event.setType("order");

        withLevel(Level.INFO, () -> handler.onEvent(event, 8, false));

        assertThat(output).doesNotContain("处理 sequence=");
    }

    private void withLevel(Level level, Runnable action) {
        Logger logger = (Logger) LoggerFactory.getLogger(MessageEventHandler.class);
        Level original = logger.getLevel();
        logger.setLevel(level);
        try {
            action.run();
        } finally {
            logger.setLevel(original);
        }
    }

    @Test
    @DisplayName("消费完成后立即释放 payload：环里的对象复用时不会一直拎着上一条消息")
    void releasesPayloadAfterConsume() {
        MessageEventHandler handler = new MessageEventHandler(new MessageProcessor());
        MessageEvent event = new MessageEvent();
        event.setId(9L);
        event.setType("order");
        event.setPayload("x".repeat(1024 * 1024));

        handler.onEvent(event, 0, false);

        assertThat(event.getPayload()).as("payload 引用必须放掉，否则 1024 个槽各挂一条大消息").isNull();
        assertThat(event.getId()).isEqualTo(9L);
        assertThat(event.getType()).isEqualTo("order");
    }

    @Test
    @DisplayName("消费失败时也释放 payload，但 id/type 留给异常处理器写日志")
    void releasesPayloadEvenOnFailure() {
        MessageEventHandler handler = new MessageEventHandler(new MessageProcessor());
        MessageEvent event = new MessageEvent();
        event.setId(10L);
        event.setType("fail");
        event.setPayload("big");

        assertThatThrownBy(() -> handler.onEvent(event, 0, false))
                .isInstanceOf(IllegalStateException.class);

        assertThat(event.getPayload()).isNull();
        // 不能用 reset() 一把清空：LoggingExceptionHandler 正是靠这两个字段定位坏消息
        assertThat(event.getId()).isEqualTo(10L);
        assertThat(event.getType()).isEqualTo("fail");
    }
}
