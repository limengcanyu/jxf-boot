package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.support.TenantContext;
import org.asura.test.container.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 租户隔离：换一个租户上下文后，别的租户的数据必须完全不可见、不可改。
 *
 * <p>这类测试不能只测"插进去能查出来"，必须验证<b>越权路径</b>。</p>
 */
@SpringBootTest
class TenantIsolationIT extends AbstractPostgresIntegrationTest {

    @Autowired
    private CompanyService companyService;

    @Autowired
    private CompanyMapper companyMapper;

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("租户 A 的数据对租户 B 不可见")
    void shouldIsolateSelect() {
        TenantContext.set("tenant_a_" + suffix());
        Company company = companyService.create("A 公司", "IT", new BigDecimal("1.00"), null);

        TenantContext.set("tenant_b_" + suffix());
        assertThat(companyMapper.selectById(company.getId())).isNull();
        assertThat(companyService.page(null, "A 公司", 1, 10).records()).isEmpty();
    }

    @Test
    @DisplayName("租户 B 改不动租户 A 的数据")
    void shouldIsolateUpdate() {
        TenantContext.set("tenant_a_" + suffix());
        Company company = companyService.create("A 独有公司", "IT", new BigDecimal("1.00"), null);

        TenantContext.set("tenant_b_" + suffix());
        Company patch = new Company();
        patch.setId(company.getId());
        patch.setName("被篡改");
        assertThat(companyMapper.updateById(patch)).isZero();
    }

    @Test
    @DisplayName("没有租户上下文时直接报错，而不是查出全表")
    void shouldFailWithoutTenant() {
        TenantContext.clear();
        assertThatThrownBy(TenantContext::require)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("租户上下文缺失");
    }

    private String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}