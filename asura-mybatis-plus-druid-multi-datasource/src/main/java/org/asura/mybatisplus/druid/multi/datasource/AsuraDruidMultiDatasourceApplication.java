package org.asura.mybatisplus.druid.multi.datasource;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 固定多数据源示例：三个独立的库（用户库 / 公司库 / 订单库），
 * 通过注解在方法边界切换连接，演示事务边界在切库场景下的真实行为。
 */
@SpringBootApplication
public class AsuraDruidMultiDatasourceApplication {

    public static void main(String[] args) {
        SpringApplication.run(AsuraDruidMultiDatasourceApplication.class, args);
    }
}
