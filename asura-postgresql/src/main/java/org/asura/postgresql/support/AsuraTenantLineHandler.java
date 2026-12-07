package org.asura.postgresql.support;

import com.baomidou.mybatisplus.extension.plugins.handler.TenantLineHandler;
import java.util.Set;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.expression.StringValue;

/**
 * 租户条件注入器：所有走 MyBatis 的 SQL 自动补 {@code tenant_id = ?}。
 *
 * <p>两个坑：</p>
 * <ol>
 *   <li>租户值不能写成固定的字符串常量（原模块写死 {@code tenant_000000}），否则多租户形同虚设，
 *       而且所有租户的数据会互相可见。</li>
 *   <li>没有 {@code tenant_id} 列的表（字典表、迁移记录表）必须放进 {@link #ignoreTable}，
 *       否则这些表的 SQL 会因为多了不存在的字段直接报错。</li>
 * </ol>
 */
public class AsuraTenantLineHandler implements TenantLineHandler {

    private final String defaultTenantId;

    /** 不带 tenant_id 的表，SQL 不注入租户条件。 */
    private static final Set<String> IGNORED_TABLES = Set.of("flyway_schema_history");

    public AsuraTenantLineHandler(String defaultTenantId) {
        this.defaultTenantId = defaultTenantId;
    }

    @Override
    public Expression getTenantId() {
        String tenantId = TenantContext.get();
        return new StringValue(tenantId == null || tenantId.isBlank() ? defaultTenantId : tenantId);
    }

    @Override
    public String getTenantIdColumn() {
        return "tenant_id";
    }

    @Override
    public boolean ignoreTable(String tableName) {
        return IGNORED_TABLES.contains(tableName.toLowerCase());
    }
}