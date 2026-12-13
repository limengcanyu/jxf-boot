package org.asura.mybatisplus.druid.multi.datasource;

import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceContext;
import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.domain.Order;
import org.asura.mybatisplus.druid.multi.datasource.service.CompanyService;
import org.asura.mybatisplus.druid.multi.datasource.service.OrderService;
import org.asura.mybatisplus.druid.multi.datasource.service.UserService;
import org.asura.mybatisplus.druid.multi.datasource.testsupport.AbstractMultiDataSourceIT;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 路由的基础行为：三个服务各自打自己的库、上下文用完即清、嵌套调用能回到外层库。
 */
@SpringBootTest
class MultiDataSourceRoutingIT extends AbstractMultiDataSourceIT {

    @DynamicPropertySource
    static void datasources(DynamicPropertyRegistry registry) {
        registerDataSources(registry, "routing");
    }


    @Autowired
    UserService userService;

    @Autowired
    CompanyService companyService;

    @Autowired
    OrderService orderService;

    @Test
    void eachServiceReadsItsOwnDatabase() {
        assertThat(userService.findAll())
                .extracting(user -> user.username())
                .containsExactly("alice", "bob", "carol");

        assertThat(companyService.findAll())
                .extracting(company -> company.code())
                .containsExactly("C001", "C002");

        assertThat(orderService.findAll())
                .extracting(order -> order.orderNo())
                .containsExactly("SO-20260101-0001");
    }

    @Test
    void orderAggregateReadsItemsFromTheSameDatabase() {
        Order order = orderService.require(1L);

        assertThat(order.items())
                .extracting(item -> item.productName())
                .containsExactly("机械键盘", "鼠标垫");
        assertThat(order.amount()).isEqualByComparingTo("259.00");
    }

    @Test
    void contextIsClearedAfterEachServiceCall() {
        userService.findAll();

        assertThat(DataSourceContext.current()).isNull();
    }

    @Test
    void nestedServiceCallRestoresOuterDatabase() {
        DataSourceContext.runWith(Database.COMPANY, () -> {
            assertThat(DataSourceContext.current()).isEqualTo(Database.COMPANY);

            // 内部会切到用户库，返回后必须回到外层指定的公司库
            assertThat(userService.findAll()).hasSize(3);

            assertThat(DataSourceContext.current()).isEqualTo(Database.COMPANY);
        });
    }

    @Test
    void differentDatabasesDoNotShareTables() {
        // 公司库里没有 t_user：如果路由失效、所有 SQL 都打到默认库，这里就会拿到 3 条
        assertThat(companyService.findAll()).hasSize(2);
        assertThat(userService.findAll()).hasSize(3);
    }
}
