package org.asura.admin.client.controller;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 被监控端的一个业务接口。
 *
 * <p>它的作用是让控制台里有东西可看：{@code /metrics} 里的
 * {@code asura_admin_client_hello_total} 会随调用增长，可以在 SBA 的 Metrics 页里直接画出来。
 * 只有一个纯内存计数，不需要数据库。
 */
@RestController
@RequestMapping("/api")
public class DemoController {

    private final Counter helloCounter;

    public DemoController(MeterRegistry registry) {
        this.helloCounter = Counter.builder("asura.admin.client.hello")
                .description("被监控端 hello 接口的调用次数")
                .register(registry);
    }

    @GetMapping("/hello/{name}")
    public Greeting hello(@PathVariable String name) {
        helloCounter.increment();
        return new Greeting(name, "hello from asura-admin client", OffsetDateTime.now());
    }

    public record Greeting(String name, String message, OffsetDateTime at) {
    }

}