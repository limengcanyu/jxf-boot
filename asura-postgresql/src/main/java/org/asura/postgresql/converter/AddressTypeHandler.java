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
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code jsonb} &lt;-&gt; {@link Address} 的类型处理器。
 *
 * <p>JDBC 没有标准的 jsonb 支持：setObject 直接传字符串会被当成 varchar，PostgreSQL 会报
 * "column address is of type jsonb but expression is of type character varying"。
 * 正确做法是用 {@link PGobject} 显式声明类型为 jsonb。</p>
 */
public class AddressTypeHandler extends BaseTypeHandler<Address> {

    private static final JsonMapper JSON = JsonMapper.builder().build();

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
        return JSON.readValue(json, Address.class);
    }

    /** 供 XML 里显式声明 {@code javaType}/{@code jdbcType} 时参考，值为 JDBC 的 OTHER。 */
    public static final int JDBC_TYPE = Types.OTHER;
}