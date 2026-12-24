package org.asura.postgresql.converter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import org.apache.ibatis.type.JdbcType;
import org.asura.postgresql.domain.Address;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.postgresql.util.PGobject;

/**
 * jsonb TypeHandler：写入必须带 {@code type=jsonb}，读出必须把 null/空白当 null。
 *
 * <p>PG 的 jsonb 参数如果只 setString，服务器会按 text 处理，遇到 jsonb 列会报
 * "column is of type jsonb but expression is of type character varying"——这正是要钉住的点。
 */
class AddressTypeHandlerTest {

    private final AddressTypeHandler handler = new AddressTypeHandler();

    @Test
    @DisplayName("setNonNullParameter：包成 PGobject(type=jsonb)，并通过 setObject 写入")
    void writesPgObject() throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class);

        handler.setNonNullParameter(ps, 3, new Address("浙江", "杭州", "文三路"), JdbcType.OTHER);

        org.mockito.ArgumentCaptor<Object> captor = org.mockito.ArgumentCaptor.forClass(Object.class);
        verify(ps).setObject(eq(3), captor.capture());

        assertThat(captor.getValue()).isInstanceOf(PGobject.class);
        PGobject pg = (PGobject) captor.getValue();
        assertThat(pg.getType()).isEqualTo("jsonb");
        assertThat(pg.getValue()).contains("\"city\":\"杭州\"").contains("\"province\":\"浙江\"");
    }

    @Test
    @DisplayName("对外声明的 JDBC 类型是 OTHER（供 XML 显式声明，不是 VARCHAR）")
    void jdbcTypeIsOther() {
        assertThat(AddressTypeHandler.JDBC_TYPE).isEqualTo(Types.OTHER);
    }

    @Test
    @DisplayName("getNullableResult(ResultSet, String)：正常 JSON 反序列化")
    void readsFromColumnName() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("address")).thenReturn("{\"province\":\"浙江\",\"city\":\"杭州\",\"street\":\"文三路\"}");

        Address address = handler.getNullableResult(rs, "address");

        assertThat(address).isEqualTo(new Address("浙江", "杭州", "文三路"));
    }

    @Test
    @DisplayName("getNullableResult(ResultSet, int)：同样能读")
    void readsFromColumnIndex() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(2)).thenReturn("{\"province\":\"浙江\",\"city\":\"杭州\",\"street\":null}");

        Address address = handler.getNullableResult(rs, 2);

        assertThat(address.city()).isEqualTo("杭州");
        assertThat(address.street()).isNull();
    }

    @Test
    @DisplayName("null / 空白 / SQL NULL → 返回 null，不抛异常（列可空）")
    void nullSafe() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("a")).thenReturn(null);
        when(rs.getString("b")).thenReturn("   ");
        // 按列号读同样是 null（驱动对 SQL NULL 返回 null）
        when(rs.getString(1)).thenReturn(null);

        assertThat(handler.getNullableResult(rs, "a")).isNull();
        assertThat(handler.getNullableResult(rs, "b")).isNull();
        assertThat(handler.getNullableResult(rs, 1)).isNull();
    }

    @Test
    @DisplayName("getNullableResult(CallableStatement, int)：存储过程返回值也能解析")
    void readsFromCallableStatement() throws SQLException {
        CallableStatement cs = mock(CallableStatement.class);
        when(cs.getString(1)).thenReturn("{\"province\":\"江苏\",\"city\":\"南京\",\"street\":\"中山路\"}");

        assertThat(handler.getNullableResult(cs, 1).city()).isEqualTo("南京");
    }

    @Test
    @DisplayName("非对象 jsonb（字符串/数组/数字）与坏 JSON → 按 null 处理，不抛异常")
    void nonObjectJsonDegradesToNull() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("str")).thenReturn("\"abc\"");
        when(rs.getString("arr")).thenReturn("[1,2]");
        when(rs.getString("num")).thenReturn("123");
        when(rs.getString("broken")).thenReturn("{oops");
        when(rs.getString("huge")).thenReturn("\"" + "x".repeat(500) + "\"");

        assertThat(handler.getNullableResult(rs, "str")).isNull();
        assertThat(handler.getNullableResult(rs, "arr")).isNull();
        assertThat(handler.getNullableResult(rs, "num")).isNull();
        assertThat(handler.getNullableResult(rs, "broken")).isNull();
        // 超长脏值只截断日志，不影响返回
        assertThat(handler.getNullableResult(rs, "huge")).isNull();
    }

    @Test
    @DisplayName("坏 JSON 的日志只留前 120 字符加省略号；恰好 120 字符时不截断、也不加省略号")
    void abbreviatesLongInvalidJsonInLog() throws SQLException {
        Logger logger = (Logger) LoggerFactory.getLogger(AddressTypeHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            // 长度恰好 120 的非法 JSON：边界是「<= 120 不截断」，差一个字符就会多出省略号
            String exact = "{" + "x".repeat(118) + "}";
            String huge = "\"" + "y".repeat(500) + "\"";
            ResultSet rs = mock(ResultSet.class);
            when(rs.getString("exact")).thenReturn(exact);
            when(rs.getString("huge")).thenReturn(huge);

            assertThat(handler.getNullableResult(rs, "exact")).isNull();
            assertThat(handler.getNullableResult(rs, "huge")).isNull();

            assertThat(appender.list).hasSize(2);
            String exactLog = appender.list.get(0).getFormattedMessage();
            String hugeLog = appender.list.get(1).getFormattedMessage();
            assertThat(exactLog).contains(exact).doesNotContain("...");
            // 只校验「原始值」那一段：日志后半段是 Jackson 自己的原文消息，会带完整脏值
            assertThat(hugeLog).contains("（原始值 \"" + "y".repeat(119) + "...）");
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    @DisplayName("setNonNullParameter 不调用 setString（避免被 PG 当 text）")
    void doesNotUseSetString() throws SQLException {
        PreparedStatement ps = mock(PreparedStatement.class);

        handler.setNonNullParameter(ps, 1, new Address("a", "b", "c"), JdbcType.OTHER);

        verify(ps, never()).setString(anyInt(), anyString());
        // 也不能用 setObject(int, String) 这个重载（同样会被当成 varchar）
        verify(ps, never()).setObject(anyInt(), anyString());
    }
}