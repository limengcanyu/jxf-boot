package org.asura.mybatisplus.druid.multi.datasource;

import javax.sql.DataSource;

import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceInitializer;
import org.asura.mybatisplus.druid.multi.datasource.datasource.RoutingDataSource;
import org.asura.mybatisplus.druid.multi.datasource.testsupport.AbstractMultiDataSourceIT;
import org.asura.mybatisplus.druid.multi.datasource.web.OrderController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文能起来，且装配的是路由数据源（@Primary），启动时三个库都建好了表。
 *
 * <p>名字是 {@code *IT}：应用真正连 MySQL 才会执行 Druid 建池和建表脚本，
 * 按仓库约定这类用例不混进 `mvn test`。
 */
@SpringBootTest
class AsuraDruidMultiDatasourceApplicationIT extends AbstractMultiDataSourceIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerDataSources(registry, "app");
    }

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("主数据源是路由数据源，初始化器与控制器都在")
    void contextLoads() {
        assertThat(context.getBean(DataSource.class)).isInstanceOf(RoutingDataSource.class);
        assertThat(context.getBean(DataSourceInitializer.class)).isNotNull();
        assertThat(context.getBean(OrderController.class)).isNotNull();
    }

}
