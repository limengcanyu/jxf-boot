package org.asura.ssl;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTPS 示例：服务端挂自签证书，客户端用独立的信任库校验。
 */
@RestController
@SpringBootApplication
public class AsuraSslApplication {

    /** 用 HTTPS 访问：https://localhost:8146/echo */
    @GetMapping("/echo")
    public String echo() {
        return "hello ssl";
    }

    public static void main(String[] args) {
        SpringApplication.run(AsuraSslApplication.class, args);
    }
}
