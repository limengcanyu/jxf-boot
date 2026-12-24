package org.asura.cosid;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * asura-cosid 的启动类：只做一件事——把 cosid 的 starter 挂到 Web 应用上。
 *
 * <p>没有 {@code @ComponentScan} 之外的额外配置：生成器、存储、机器号申领全部由
 * {@code cosid.generators.*} / {@code cosid.stores.*} 决定（见 application.yaml 与 doc/DESIGN.md），
 * 这样换存储（jdbc→redis）只改配置，不动代码。
 */
@SpringBootApplication
public class AsuraCosidApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraCosidApplication.class, args);
    }
}