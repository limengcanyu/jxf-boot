package org.asura.disruptor.handler;

import org.asura.disruptor.event.MessageEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 消费异常处理器：只记录，不重抛。
 *
 * <p>这三个方法是 Disruptor 回调的边界，默认实现（{@code FatalExceptionHandler}）会
 * {@code throw}，直接把消费者线程打死。这里断言两件事：调用不抛、
 * 日志里能定位到是哪条消息（sequence + id + type）。
 */
@ExtendWith(OutputCaptureExtension.class)
class LoggingExceptionHandlerTest {

    private final LoggingExceptionHandler handler = new LoggingExceptionHandler();

    @Test
    @DisplayName("消费异常记录 sequence/id/type，且不向上抛")
    void eventExceptionIsLogged(CapturedOutput output) {
        MessageEvent event = new MessageEvent();
        event.setId(9L);
        event.setType("fail");

        assertThatCode(() -> handler.handleEventException(new IllegalStateException("boom"), 12, event))
                .doesNotThrowAnyException();

        assertThat(output)
                .contains("消费消息失败 sequence=12 id=9 type=fail")
                .contains("boom");
    }

    @Test
    @DisplayName("启动期异常只记录，不阻断 start()")
    void startExceptionIsLogged(CapturedOutput output) {
        assertThatCode(() -> handler.handleOnStartException(new IllegalStateException("start-fail")))
                .doesNotThrowAnyException();

        assertThat(output).contains("Disruptor 消费者启动失败").contains("start-fail");
    }

    @Test
    @DisplayName("停止期异常只记录，不阻断 shutdown()")
    void shutdownExceptionIsLogged(CapturedOutput output) {
        assertThatCode(() -> handler.handleOnShutdownException(new IllegalStateException("stop-fail")))
                .doesNotThrowAnyException();

        assertThat(output).contains("Disruptor 消费者停止失败").contains("stop-fail");
    }

}