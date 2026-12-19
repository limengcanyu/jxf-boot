package org.asura.postgresql.tenant;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.reflection.SystemMetaObject;
import org.apache.ibatis.session.Configuration;
import org.asura.postgresql.domain.Company;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;

/**
 * 自动填充：租户来自上下文、时间由框架填、更新只填 updatedAt。
 *
 * <p>{@code strictFill} 依赖 MyBatis-Plus 的 TableInfo（它要先知道哪些字段标了 {@code FieldFill}），
 * 所以这里手动初始化一次实体元信息，不启 Spring 容器。
 */
class AuditMetaObjectHandlerTest {

    private final AuditMetaObjectHandler handler = new AuditMetaObjectHandler();

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new Configuration(), "");
        TableInfoHelper.initTableInfo(assistant, Company.class);
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("insert：有租户上下文时填 tenantId，并且总是填创建/更新时间")
    void insertFillsTenantAndTimestamps() {
        TenantContext.set("tenant_a");
        Company company = new Company();

        handler.insertFill(SystemMetaObject.forObject(company));

        assertThat(company.getTenantId()).isEqualTo("tenant_a");
        assertThat(company.getCreatedAt()).isNotNull();
        assertThat(company.getUpdatedAt()).isNotNull();
        assertThat(company.getCreatedAt()).isEqualTo(company.getUpdatedAt());
    }

    @Test
    @DisplayName("insert：没有租户上下文时不填 tenantId（交给默认租户/数据库，不写 null）")
    void insertWithoutTenant() {
        Company company = new Company();

        handler.insertFill(SystemMetaObject.forObject(company));

        assertThat(company.getTenantId()).isNull();
        assertThat(company.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("insert：空白租户同样不填")
    void insertWithBlankTenant() {
        TenantContext.set("  ");
        Company company = new Company();

        handler.insertFill(SystemMetaObject.forObject(company));

        assertThat(company.getTenantId()).isNull();
    }

    @Test
    @DisplayName("insert：业务已经显式给了 tenantId / createdAt 时不覆盖（strict 填充只填空值）")
    void insertDoesNotOverwriteExplicitValues() {
        TenantContext.set("tenant_a");
        Company company = new Company();
        company.setTenantId("tenant_mine");
        var fixed = java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z");
        company.setCreatedAt(fixed);

        handler.insertFill(SystemMetaObject.forObject(company));

        assertThat(company.getTenantId()).isEqualTo("tenant_mine");
        assertThat(company.getCreatedAt()).isEqualTo(fixed);
    }

    @Test
    @DisplayName("update：updatedAt 为空时填当前时间，createdAt/tenantId 不动")
    void updateFillsUpdatedAtWhenNull() {
        TenantContext.set("tenant_a");
        Company company = new Company();
        var created = java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z");
        company.setCreatedAt(created);
        company.setTenantId("tenant_old");

        handler.updateFill(SystemMetaObject.forObject(company));

        assertThat(company.getUpdatedAt()).isAfter(created);
        assertThat(company.getCreatedAt()).isEqualTo(created);
        assertThat(company.getTenantId()).isEqualTo("tenant_old");
    }

    @Test
    @DisplayName("update：已有 updatedAt 时不覆盖（strictUpdateFill 只填空值，所以更新用的实体要显式置空）")
    void updateKeepsExistingUpdatedAt() {
        Company company = new Company();
        var fixed = java.time.OffsetDateTime.parse("2020-01-01T00:00:00Z");
        company.setUpdatedAt(fixed);

        handler.updateFill(SystemMetaObject.forObject(company));

        assertThat(company.getUpdatedAt()).isEqualTo(fixed);
    }
}