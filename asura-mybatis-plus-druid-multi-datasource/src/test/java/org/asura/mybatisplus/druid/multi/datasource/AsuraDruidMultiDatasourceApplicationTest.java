package org.asura.mybatisplus.druid.multi.datasource;

import javax.sql.DataSource;

import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceInitializer;
import org.asura.mybatisplus.druid.multi.datasource.datasource.RoutingDataSource;
import org.asura.mybatisplus.druid.multi.datasource.web.OrderController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文能起来，且装配的是路由数据源（@Primary），启动时三个库都建好了表。
 */
@SpringBootTest
@TestPropertySource(properties = {
        "asura.datasource.user.url=jdbc:h2:mem:ctx_user;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.company.url=jdbc:h2:mem:ctx_company;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "asura.datasource.order.url=jdbc:h2:mem:ctx_order;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"
})
class AsuraDruidMultiDatasourceApplicationTest {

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