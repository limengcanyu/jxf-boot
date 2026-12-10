package org.asura.redisson.remote;

import org.asura.redisson.interfaces.HelloService;
import org.asura.redisson.interfaces.dto.HelloReply;
import org.asura.redisson.interfaces.dto.HelloRequest;
import org.asura.test.container.AbstractRedisIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 远程服务端到端：真发到 Redis、真由注册的实例执行、真把结果编码回来。
 *
 * <p>这条链路最容易坏在"编解码"上——服务端执行成功、客户端反序列化失败，
 * 表现为一个跟业务毫无关系的 {@code InvalidDefinitionException}。所以断言必须覆盖 DTO 的每个字段，
 * 尤其是 {@code Instant}。</p>
 */
@SpringBootTest
class RemoteServiceIT extends AbstractRedisIntegrationTest {

    @Autowired
    RedissonClient redissonClient;

    HelloService remote;

    @BeforeEach
    void setUp() {
        remote = redissonClient.getRemoteService().get(HelloService.class);
    }

    @Test
    void returnsDtoWithAllFieldsIntact() {
        HelloReply reply = remote.hello(HelloRequest.of("asura"));

        assertThat(reply.text()).isEqualTo("hello asura");
        assertThat(reply.servedBy()).isEqualTo("asura-redisson-local");
        // Instant 能往返，说明 codec 装上了 JavaTimeModule；装不上这里会抛反序列化异常
        assertThat(reply.servedAt()).isNotNull().isCloseTo(Instant.now(), within(Duration.ofSeconds(10)));
    }

    @Test
    void repeatIsAppliedOnTheServerSide() {
        HelloReply reply = remote.hello(new HelloRequest("asura", 3));

        assertThat(reply.text()).isEqualTo("hello asura hello asura hello asura");
    }

    @Test
    void pingReturnsServerClock() {
        long before = System.currentTimeMillis();

        long server = remote.ping();

        assertThat(server).isBetween(before, System.currentTimeMillis());
    }

    @Test
    void handlesConcurrentCallsWithoutMixingResults() {
        List<String> texts = IntStream.rangeClosed(1, 8)
                .parallel()
                .mapToObj(i -> remote.hello(new HelloRequest("u" + i, i)).text())
                .toList();

        assertThat(texts).hasSize(8).doesNotHaveDuplicates();
    }
}
