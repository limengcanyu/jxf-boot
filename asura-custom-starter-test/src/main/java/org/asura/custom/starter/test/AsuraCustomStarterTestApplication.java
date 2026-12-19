package org.asura.custom.starter.test;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * asura-custom-starter 的使用方示例。
 *
 * <p>这个模块刻意保持"薄"：它不实现业务，只演示一个第三方服务该怎么用 starter。
 * 想看 starter 内部做了什么，去 asura-custom-starter。
 */
@SpringBootApplication
public class AsuraCustomStarterTestApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraCustomStarterTestApplication.class, args);
    }
}
