package org.asura;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 模块唯一启动类。
 *
 * <p>原来 sentinel 与 resilience4j 各有一个 {@code @SpringBootApplication}，都按 8080 默认端口启动，
 * 谁先起谁占坑；而测试则依赖"测试类所在包向上找配置类"分别找到对方，属于靠包结构维系的隐式约定。
 * 现在合并成一个，用 profile（{@code sentinel} / {@code resilience4j}）切换要演示的能力。
 */
@SpringBootApplication
public class AsuraResilienceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraResilienceApplication.class, args);
    }
}
