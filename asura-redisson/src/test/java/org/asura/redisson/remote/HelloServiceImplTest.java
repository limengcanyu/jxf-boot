package org.asura.redisson.remote;

import static org.assertj.core.api.Assertions.assertThat;

import org.asura.redisson.interfaces.HelloService;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class HelloServiceImplTest {

    private final HelloServiceImpl service = new HelloServiceImpl("unit-1");

    @Test
    @DisplayName("hello 按 repeat 重复并去掉首尾空格，实例标识原样带回")
    void helloRepeatsAndCarriesInstanceId() {
        HelloReply reply = service.hello(new HelloRequest("asura", 3));

        assertThat(reply.text()).isEqualTo("hello asura hello asura hello asura");
        assertThat(reply.servedBy()).isEqualTo("unit-1");
        assertThat(reply.servedAt()).isNotNull();
    }

    @Test
    @DisplayName("repeat=1 时不带尾随空格（strip 过）")
    void singleRepeatHasNoTrailingSpace() {
        assertThat(service.hello(HelloRequest.of("asura")).text()).isEqualTo("hello asura");
    }

    @Test
    @DisplayName("ping 返回当前时间，用于探测服务端是否在线")
    void pingReturnsServerClock() {
        long before = System.currentTimeMillis();

        long pinged = service.ping();

        assertThat(pinged).isBetween(before, System.currentTimeMillis());
    }
}
