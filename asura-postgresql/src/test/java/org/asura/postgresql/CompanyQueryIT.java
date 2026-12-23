package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.asura.postgresql.domain.Address;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.IndustryStat;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.postgresql.web.PageResult;
import org.asura.test.container.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * PostgreSQL 特有能力的验证：分组聚合、jsonb 查询、ON CONFLICT 幂等导入。
 */
@SpringBootTest
class CompanyQueryIT extends AbstractPostgresIntegrationTest {

    @Autowired
    private CompanyService companyService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void bindTenant() {
        // 每个测试用独立租户，避免聚合统计互相干扰
        TenantContext.set("tenant_query_" + UUID.randomUUID().toString().substring(0, 8));
        jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("按行业聚合返回数量、平均薪酬、薪酬总额")
    void shouldAggregateByIndustry() {
        companyService.create("聚合A", "IT", new BigDecimal("100.00"), null);
        companyService.create("聚合B", "IT", new BigDecimal("300.00"), null);
        companyService.create("聚合C", "制造", new BigDecimal("200.00"), null);

        List<IndustryStat> stats = companyService.statsByIndustry();

        assertThat(stats).extracting(IndustryStat::industry).containsExactlyInAnyOrder("IT", "制造");
        IndustryStat it = stats.stream().filter(s -> "IT".equals(s.industry())).findFirst().orElseThrow();
        assertThat(it.companyCount()).isEqualTo(2);
        assertThat(it.avgSalary()).isEqualByComparingTo("200.00");
        assertThat(it.totalBudget()).isEqualByComparingTo("400.00");
    }

    @Test
    @DisplayName("jsonb 字段可以按内部键查询")
    void shouldQueryByJsonbField() {
        String city = "城市-" + UUID.randomUUID();
        companyService.create("jsonb公司A", "IT", new BigDecimal("1.00"), new Address("浙江省", city, "某路 1 号"));
        companyService.create("jsonb公司B", "IT", new BigDecimal("1.00"), new Address("浙江省", city, "某路 2 号"));
        companyService.create("jsonb公司C", "IT", new BigDecimal("1.00"), new Address("江苏省", "南京市", "某路 3 号"));

        assertThat(companyService.countByCity(city)).isEqualTo(2);
    }

    @Test
    @DisplayName("同一批数据导入两次，第二次新增 0 条")
    void shouldImportIdempotently() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        List<Company> batch = List.of(company("导入A-" + tag), company("导入B-" + tag));

        int first = companyService.importBatch(batch);
        int second = companyService.importBatch(List.of(company("导入A-" + tag), company("导入B-" + tag)));

        assertThat(first).isEqualTo(2);
        assertThat(second).isZero();
    }

    @Test
    @DisplayName("批量导入的租户由当前上下文决定，不依赖实体字段")
    void shouldUseContextTenantForImport() {
        String tenant = TenantContext.require();
        Company company = company("租户校验-" + UUID.randomUUID());

        companyService.importBatch(List.of(company));

        Company loaded = companyService.page(null, company.getName(), 1, 10).records().get(0);
        assertThat(loaded.getTenantId()).isEqualTo(tenant);
    }

    @Test
    @DisplayName("keyword 里的 % 是字面量：搜 % 只命中名字里真带 % 的公司，不是全表")
    void shouldEscapeLikeWildcards() {
        companyService.create("普通公司-" + UUID.randomUUID(), "IT", new BigDecimal("1.00"), null);
        companyService.create("百分百100%公司", "IT", new BigDecimal("1.00"), null);

        // "%" 不转义时这里会返回当前租户下的全部记录（含上面两家），转义后只命中名字里带 % 的那家
        List<Company> hit = companyService.page(null, "%", 1, 100).records();

        assertThat(hit).extracting(Company::getName).containsExactly("百分百100%公司");
    }

    @Test
    @DisplayName("keyword 里的 _ 是字面量：不会匹配任意单字符")
    void shouldEscapeUnderscore() {
        companyService.create("abc", "IT", new BigDecimal("1.00"), null);
        companyService.create("a_c", "IT", new BigDecimal("1.00"), null);

        List<Company> hit = companyService.page(null, "a_c", 1, 100).records();

        assertThat(hit).extracting(Company::getName).containsExactly("a_c");
    }

    @Test
    @DisplayName("一条坏 address 不毁整页：其余公司照常返回，坏的那条地址为 null")
    void dirtyAddressDoesNotBreakPage() {
        Company good = companyService.create("好地址公司", "IT", new BigDecimal("1.00"),
                new Address("浙江省", "杭州市", "文一路"));
        Company bad = companyService.create("坏地址公司", "IT", new BigDecimal("2.00"), null);
        // 直接写库造脏：jsonb 列没有 schema 约束，历史数据可能是字符串/数组/数字
        jdbcTemplate.update("update company set address = '\"abc\"'::jsonb where id = ?", bad.getId());

        PageResult<Company> page = companyService.page("IT", null, 1, 10);

        assertThat(page.records()).hasSize(2);
        assertThat(page.records()).filteredOn(c -> c.getId().equals(good.getId()))
                .singleElement()
                .satisfies(c -> assertThat(c.getAddress()).isEqualTo(new Address("浙江省", "杭州市", "文一路")));

        Company reloaded = companyService.require(bad.getId());
        assertThat(reloaded.getName()).isEqualTo("坏地址公司");
        assertThat(reloaded.getIndustry()).isEqualTo("IT");
        assertThat(reloaded.getAddress()).isNull();
    }

    private Company company(String name) {
        Company company = new Company();
        company.setName(name);
        company.setIndustry("导入");
        company.setSalaryBudget(new BigDecimal("1000.00"));
        return company;
    }
}