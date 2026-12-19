package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.asura.mybatisplus.druid.multi.datasource.datasource.DataSourceContext;
import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 反面样例本身的行为：两条 SQL 都执行、第二条确实在“订单库上下文”里跑、最后抛异常。
 *
 * <p>真实环境里第二条 SQL 会因为事务已绑定用户库连接而打到用户库（表不存在）；
 * 这里只验证编排，不重复 IT 的数据库断言。
 */
class CrossDatabaseTxDemoTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);

    @AfterEach
    void tearDown() {
        DataSourceContext.clear();
    }

    @Test
    @DisplayName("第二条写入发生在 ORDER 上下文，抛异常后上下文清空")
    void writesTwiceThenFails() {
        AtomicReference<Database> firstContext = new AtomicReference<>();
        AtomicReference<Database> secondContext = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        when(jdbcTemplate.update(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstContext.set(DataSourceContext.current());
            } else {
                secondContext.set(DataSourceContext.current());
            }
            return 1;
        });

        CrossDatabaseTxDemo demo = new CrossDatabaseTxDemo(jdbcTemplate);

        assertThatThrownBy(() -> demo.writeUserThenOrderAndFail("alice"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("事务内切库无效");

        verify(jdbcTemplate, times(2)).update(anyString(), any(Object[].class));
        assertThat(firstContext.get()).isNull();
        assertThat(secondContext.get()).isEqualTo(Database.ORDER);
        assertThat(DataSourceContext.current()).isNull();
    }

}