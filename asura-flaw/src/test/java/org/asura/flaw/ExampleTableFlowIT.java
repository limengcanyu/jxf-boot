package org.asura.flaw;

import static org.assertj.core.api.Assertions.assertThat;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import org.asura.flaw.dao.entity.ExampleTable;
import org.asura.flaw.service.ExampleTableService;
import org.asura.test.container.AbstractMySQLIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/**
 * 对着真实 MySQL 验证"预编译参数绑定确实挡住了注入"。
 *
 * <p>这个模块的价值全在这一条对照上：同一个查询，把用户输入当参数（{@code #{}}）时
 * {@code 1' OR '1'='1} 只是一个查不到东西的字符串；如果改成 {@code ${}} 拼接，它就会把整张表捞出来。
 * 纯单元测试证明不了这一点——必须让 MySQL 真的解析这条 SQL。
 *
 * <p>同时把 mapper XML 与建表脚本对齐：原来 select 里带了 {@code password} 列而建表语句没有，
 * 这种错误只有连上真库执行一次才会暴露（Unknown column），H2 的宽松模式反而会放过。
 */
@SpringBootTest
@TestPropertySource(properties = {
        // 主配置用 p6spy 驱动，容器给的却是普通 jdbc:mysql url，这里换成原生驱动
        "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
        // 每次起测试上下文都按 schema-mysql.sql 建表
        "spring.sql.init.mode=always",
        "spring.sql.init.schema-locations=classpath:db/schema-mysql.sql"
})
class ExampleTableFlowIT extends AbstractMySQLIntegrationTest {

    @Autowired
    private ExampleTableService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clean() {
        jdbcTemplate.update("delete from example_table");
    }

    private ExampleTable row(String userId, String zhName, String password) {
        ExampleTable row = new ExampleTable();
        row.setUserId(userId);
        row.setZhName(zhName);
        row.setPassword(password);
        row.setAge(30);
        row.setAddress("地址-" + userId);
        return row;
    }

    @Test
    @DisplayName("建表脚本与 mapper 的列一一对应，password 不再是 Unknown column")
    void schemaMatchesMapperColumns() {
        service.save(row("u1", "张三", "p@ss"));

        ExampleTable loaded = service.getById(service.list().get(0).getId());

        assertThat(loaded.getUserId()).isEqualTo("u1");
        assertThat(loaded.getPassword()).isEqualTo("p@ss");
        assertThat(loaded.getZhName()).isEqualTo("张三");
    }

    @Test
    @DisplayName("getListByUserId 走 LIKE 模糊匹配，% 通配符由 SQL 提供而不是拼进去")
    void listByUserIdUsesLike() {
        service.save(row("user-001", "甲", "x"));
        service.save(row("user-002", "乙", "y"));
        service.save(row("other-003", "丙", "z"));

        List<ExampleTable> matched = service.getListByUserId("user");

        assertThat(matched).extracting(ExampleTable::getUserId)
                .containsExactlyInAnyOrder("user-001", "user-002");
        assertThat(service.getListByUserId("nobody")).isEmpty();
    }

    @Test
    @DisplayName("把注入串当参数传进来只会查不到数据，不会把整表捞出来")
    void injectionPayloadIsTreatedAsData() {
        service.save(row("user-001", "甲", "x"));
        service.save(row("user-002", "乙", "y"));

        // 如果这条 SQL 是拼出来的，下面的参数会让 where 恒真、返回上面两行
        List<ExampleTable> matched = service.getListByUserId("1' OR '1'='1");

        assertThat(matched).isEmpty();
        assertThat(service.list()).hasSize(2);
    }

    @Test
    @DisplayName("用户输入里的 % 不会变成通配符：搜 % 只命中真的含 % 的行")
    void percentInUserInputIsNotAWildcard() {
        service.save(row("user-001", "甲", "x"));
        service.save(row("100%", "乙", "y"));

        // 不转义的话 % 就是通配符，这条查询会把两行都捞出来
        assertThat(service.getListByUserId("%")).extracting(ExampleTable::getUserId)
                .containsExactly("100%");
        assertThat(service.getListByUserId("user")).extracting(ExampleTable::getUserId)
                .containsExactly("user-001");
    }

    @Test
    @DisplayName("分页插件真的生效：一页一条，total 是全量")
    void paginationInterceptorWorks() {
        service.save(row("user-001", "甲", "x"));
        service.save(row("user-002", "乙", "y"));

        Page<ExampleTable> page = service.page(new Page<>(1, 1));

        assertThat(page.getRecords()).hasSize(1);
        assertThat(page.getTotal()).isEqualTo(2);
    }
}