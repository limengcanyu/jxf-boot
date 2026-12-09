package org.asura.shardingsphere;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * ShardingSphere 5.5 规则示例集：一套代码，五个 profile，每个 profile 一套规格。
 *
 * <p>用 {@code --spring.profiles.active=sharding-tables} 这类方式切换，规则文件与建表脚本都跟着 profile 走。
 */
@SpringBootApplication
public class AsuraShardingSphereApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraShardingSphereApplication.class, args);
    }

}
