package org.asura.batch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Batch 示例：chunk、tasklet 流水线、清理三种 job，全部通过 HTTP 触发。
 */
@SpringBootApplication
public class AsuraBatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraBatchApplication.class, args);
    }
}
