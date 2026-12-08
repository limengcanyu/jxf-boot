package org.asura.async;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 异步示例：@Async 并行取数、上下文跨线程传递、void 异步的异常兜底、超时降级。
 */
@SpringBootApplication
public class AsuraAsyncApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraAsyncApplication.class, args);
    }
}
