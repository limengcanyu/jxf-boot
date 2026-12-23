package org.asura.postgresql.converter;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;
import org.asura.postgresql.domain.Address;
import org.postgresql.util.PGobject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code jsonb} &lt;-&gt; {@link Address} 的类型处理器。
 *
 * <p>JDBC 没有标准的 jsonb 支持：setObject 直接传字符串会被当成 varchar，PostgreSQL 会报
 * "column address is of type jsonb but expression is of type character varying"。
 * 正确做法是用 {@link PGobject} 显式声明类型为 jsonb。</p>
 *
 * <p>读方向对坏数据降级：jsonb 列本身不受 schema 约束，库里可能躺着 {@code "abc"}、
 * {@code [1,2]}、{@code 123} 这类非对象值。一条坏地址不该让整行读不出来——公司还有名称、
 * 行业等可用信息，列表页更不该因为一行坏数据整页 500。此时按"没有地址"处理并留 warn 供排查。</p>
 */
public class AddressTypeHandler extends BaseTypeHandler<Address> {

    private static final Logger LOG = LoggerFactory.getLogger(AddressTypeHandler.class);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** warn 日志里保留的原始 JSON 上限，避免大对象刷日志。 */
    private static final int MAX_LOG_LENGTH = 120;

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, Address parameter, JdbcType jdbcType)
            throws SQLException {
        PGobject jsonb = new PGobject();
        jsonb.setType("jsonb");
        jsonb.setValue(JSON.writeValueAsString(parameter));
        ps.setObject(i, jsonb);
    }

    @Override
    public Address getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return parse(rs.getString(columnName));
    }

    @Override
    public Address getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return parse(rs.getString(columnIndex));
    }

    @Override
    public Address getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return parse(cs.getString(columnIndex));
    }

    private Address parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON.readValue(json, Address.class);
        } catch (JacksonException e) {
            LOG.warn("address 列不是合法的 JSON 对象，按空地址处理（原始值 {}）：{}",
                    abbreviate(json), e.getOriginalMessage());
            return null;
        }
    }

    private static String abbreviate(String json) {
        return json.length() <= MAX_LOG_LENGTH ? json : json.substring(0, MAX_LOG_LENGTH) + "...";
    }

    /** 供 XML 里显式声明 {@code javaType}/{@code jdbcType} 时参考，值为 JDBC 的 OTHER。 */
    public static final int JDBC_TYPE = Types.OTHER;
}