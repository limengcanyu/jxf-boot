package org.asura.deploy.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;

/**
 * 容器里的那个"应用"。
 *
 * <p>返回 {@code env} 字段是有意的：它来自 {@code env.current}，由
 * {@code application-dev.properties} / {@code application-prd.properties} 提供。
 * 早期版本这两个文件只写了一行没人读的配置，profile 配没配对从外部完全看不出来；
 * 现在把 {@code --spring.profiles.active=prd} 传进容器就能直接在响应里看到区别，
 * 也就能证明"打进镜像里的 jar 真的读到了外部传进来的 profile"。
 */
@RestController
public class HelloController {

    private final String env;

    public HelloController(@Value("${env.current:unknown}") String env) {
        this.env = env;
    }

    @GetMapping("/hello")
    public Greeting hello() {
        return new Greeting(env, OffsetDateTime.now());
    }

    public record Greeting(String env, OffsetDateTime at) {
    }

}