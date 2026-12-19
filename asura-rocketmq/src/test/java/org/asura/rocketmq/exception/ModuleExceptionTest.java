package org.asura.rocketmq.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 异常是"日志里唯一能定位的信息"：原来发不出去只有一句失败，看不出是哪个运单、哪个 namesrv。
 * 这里锁的是"消息里必须带定位要素"这件事，而不是异常类本身。
 */
@DisplayName("模块异常：消息里带定位要素")
class ModuleExceptionTest {

    @Test
    @DisplayName("ParcelNotFoundException 把运单号写进消息")
    void parcelNotFound() {
        ParcelNotFoundException e = new ParcelNotFoundException("WB-123");

        assertThat(e.getMessage()).isEqualTo("运单不存在: WB-123");
        assertThat(e).isInstanceOf(RuntimeException.class);
    }

    @Test
    @DisplayName("TraceRejectedException 原样保留原因")
    void traceRejected() {
        assertThat(new TraceRejectedException("EXCEPTION 状态请走 /alerts").getMessage())
                .contains("/alerts");
    }

    @Test
    @DisplayName("TracePublishException 两种构造：带/不带根因")
    void tracePublish() {
        IOException cause = new IOException("connection reset");
        TracePublishException withCause = new TracePublishException("发送轨迹失败", cause);
        TracePublishException withoutCause = new TracePublishException("broker 未确认写入");

        assertThat(withCause.getCause()).isSameAs(cause);
        assertThat(withoutCause.getCause()).isNull();
        assertThat(withoutCause.getMessage()).contains("broker");
    }

    @Test
    @DisplayName("TraceEncodeException / TraceDecodeException 都保留根因，排查时要看底层 Jackson 报错")
    void codecExceptions() {
        RuntimeException cause = new RuntimeException("bad json");

        assertThat(new TraceEncodeException("序列化失败", cause).getCause()).isSameAs(cause);
        assertThat(new TraceDecodeException("无法解析", cause).getCause()).isSameAs(cause);
    }
}