package org.asura.postgresql;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * asura-postgresql：PostgreSQL + MyBatis-Plus 生产级示例。
 *
 * <p>{@code @MapperScan} 的包名必须与实际 Mapper 所在包一致：
 * 原模块写的是 {@code com.spring.boot.postgres.dao.mapper}，与代码包对不上，Mapper 从未被注册。</p>
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("org.asura.postgresql.mapper")
public class AsuraPostgresApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraPostgresApplication.class, args);
    }
}