package org.asura.mybatisplus.druid.dynamic.datasource.tenant;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 建表 + 种子：mock 掉 JDBC，只验证“下发了几条 INSERT、tag 对不对”。
 *
 * <p>DDL 语法能不能在 MySQL 上跑由 IT 负责（{@code schema.sql} 里的 {@code UNIQUE KEY}
 * 在 H2 的 MySQL 兼容模式下是过不去的，这也正是本轮换真库的原因之一）。
 */
class TenantSchemaTest {

    private DataSource dataSource;
    private Statement statement;
    private PreparedStatement prepared;
    private ResultSet resultSet;
    private long existingRows;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        statement = mock(Statement.class);
        prepared = mock(PreparedStatement.class);
        resultSet = mock(ResultSet.class);

        when(dataSource.getConnection()).thenReturn(connection);
        // 告诉 JdbcTemplate 这是 MySQL：否则它退回按 SQLState 子类翻译，
        // 1062 会被翻成 DataIntegrityViolationException 而不是 DuplicateKeyException
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        when(metaData.getDatabaseProductName()).thenReturn("MySQL");
        when(connection.getMetaData()).thenReturn(metaData);
        when(connection.getAutoCommit()).thenReturn(true);
        when(connection.createStatement()).thenReturn(statement);
        // ScriptUtils 用 getMoreResults()/getUpdateCount() 判断还有没有结果集，默认值会死循环
        when(statement.getUpdateCount()).thenReturn(-1);
        // 无参查询走 Statement.executeQuery；带参 insert 走 PreparedStatement
        when(statement.executeQuery(anyString())).thenReturn(resultSet);
        when(statement.getMoreResults()).thenReturn(false);
        when(connection.prepareStatement(anyString())).thenReturn(prepared);
        when(prepared.executeQuery()).thenReturn(resultSet);
        ResultSetMetaData meta = mock(ResultSetMetaData.class);
        when(meta.getColumnCount()).thenReturn(1);
        when(resultSet.getMetaData()).thenReturn(meta);
        when(resultSet.next()).thenReturn(true, false, true, false, true, false);
        when(resultSet.getLong(1)).thenAnswer(invocation -> existingRows);
        when(prepared.executeUpdate()).thenReturn(1);
    }

    @Test
    @DisplayName("内置库有各自的种子数据：platform 2 条、tenant_a 3 条、tenant_b 1 条")
    void seedsBuiltinTenants() throws Exception {
        existingRows = 0;
        new TenantSchema().initialize(dataSource, "platform");
        verify(prepared, times(2)).executeUpdate();

        // schema.sql 的 DDL 走 ScriptUtils → Statement.execute(sql)。跳过它的话新租户库里没有 t_user，
        // 后面两条 INSERT 只是打给 mock 的，真库上第一个请求就 Table not found
        ArgumentCaptor<String> ddl = ArgumentCaptor.forClass(String.class);
        verify(statement, org.mockito.Mockito.atLeastOnce()).execute(ddl.capture());
        assertThat(ddl.getAllValues()).anySatisfy(sql -> assertThat(sql).containsIgnoringCase("CREATE TABLE"));

        new TenantSchema().initialize(dataSource, "tenant_a");
        verify(prepared, times(5)).executeUpdate();

        new TenantSchema().initialize(dataSource, "tenant_b");
        verify(prepared, times(6)).executeUpdate();
    }

    @Test
    @DisplayName("运行时新开的租户只灌一条 owner 种子，tag 用租户 key")
    void seedsCustomTenant() throws Exception {
        existingRows = 0;
        new TenantSchema().initialize(dataSource, "fresh_co");

        ArgumentCaptor<String> value = ArgumentCaptor.forClass(String.class);
        verify(prepared, times(1)).executeUpdate();
        verify(prepared).setString(1, "owner");
        verify(prepared).setString(2, "fresh_co 管理员");
        verify(prepared).setString(3, "fresh_co");
    }

    @Test
    @DisplayName("库里已有数据时直接返回，重复启动不会重复灌种子")
    void skipsSeedsWhenTableAlreadyPopulated() throws Exception {
        existingRows = 3;

        new TenantSchema().initialize(dataSource, "tenant_a");

        verify(prepared, never()).executeUpdate();
    }

    @Test
    @DisplayName("两个实例同时冷启动、抢着灌同一批种子时，撞唯一键的那一条安静跳过")
    void duplicateSeedIsTolerated() throws Exception {
        existingRows = 0;
        // 第一个实例刚灌完 alice，第二个实例的 INSERT 撞 uk_t_user_username
        when(prepared.executeUpdate())
                .thenThrow(new SQLIntegrityConstraintViolationException("Duplicate entry 'alice'", "23000", 1062))
                .thenReturn(1);

        // 不吞这个异常的话，它会在 ApplicationRunner 里冒出去，整个实例起不来
        new TenantSchema().initialize(dataSource, "tenant_a");

        verify(prepared, times(3)).executeUpdate();
    }
}
