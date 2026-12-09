package org.asura.mybatisplus.sharding.jdbc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * MyBatis-Plus + ShardingSphere-JDBC 最小可跑集成。
 *
 * <p>两个物理库、各两张物理表，逻辑表 {@code t_order} 按 {@code user_id} 分库、按 {@code order_id} 分表。
 * 重点不是把功能堆全，而是把"分片之后 MP 的哪些默认行为会变"逐个演示清楚：
 * 主键生成、无分片键查询、分页归并、全表更新、跨库事务。
 */
@SpringBootApplication
public class AsuraShardingJdbcApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraShardingJdbcApplication.class, args);
    }
}
