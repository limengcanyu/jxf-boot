package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.asura.postgresql.domain.Address;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.service.exception.CompanyNotFoundException;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.web.PageResult;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.test.container.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 单表 CRUD 的真实行为：自增主键回填、审计字段自动填充、逻辑删除、乐观锁。
 */
@SpringBootTest
class CompanyCrudIT extends AbstractPostgresIntegrationTest {

    private static final String TENANT = "tenant_crud";

    @Autowired
    private CompanyService companyService;

    @Autowired
    private CompanyMapper companyMapper;

    @BeforeEach
    void bindTenant() {
        TenantContext.set(TENANT);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("新增后主键、租户、审计时间都被正确写入")
    void shouldFillGeneratedKeysAndAuditFields() {
        Company created = companyService.create("杭州云储科技", "IT", new BigDecimal("1200000.00"),
                new Address("浙江省", "杭州市", "文一西路 100 号"));

        assertThat(created.getId()).isNotNull();
        assertThat(created.getTenantId()).isEqualTo(TENANT);
        assertThat(created.getVersion()).isZero();
        assertThat(created.getDeleted()).isFalse();
        assertThat(created.getCreatedAt()).isNotNull();
        assertThat(created.getUpdatedAt()).isNotNull();
        // jsonb 往返：写进去的地址能原样读回来
        assertThat(created.getAddress()).isEqualTo(new Address("浙江省", "杭州市", "文一西路 100 号"));
    }

    @Test
    @DisplayName("按行业分页，且页码超界返回空页而不是第一页")
    void shouldPageByIndustry() {
        String industry = "IT-" + UUID.randomUUID();
        for (int i = 0; i < 3; i++) {
            companyService.create(industry + "-公司" + i, industry, new BigDecimal("100000.00"), null);
        }

        PageResult<Company> first = companyService.page(industry, null, 1, 2);
        assertThat(first.total()).isEqualTo(3);
        assertThat(first.records()).hasSize(2);
        assertThat(first.records()).allMatch(company -> industry.equals(company.getIndustry()));

        PageResult<Company> overflow = companyService.page(industry, null, 9, 2);
        assertThat(overflow.records()).isEmpty();
    }

    @Test
    @DisplayName("分页 size 被 page-max-limit 截断，防止一次拉全表")
    void shouldCapPageSize() {
        PageResult<Company> result = companyService.page(null, null, 1, 100000);
        assertThat(result.size()).isLessThanOrEqualTo(100);
    }

    @Test
    @DisplayName("用旧版本号更新影响 0 行，即乐观锁拦截成功")
    void shouldRejectStaleVersionUpdate() {
        Company created = companyService.create("并发测试公司", "制造", new BigDecimal("50000.00"), null);

        Company firstUpdate = new Company();
        firstUpdate.setId(created.getId());
        firstUpdate.setVersion(created.getVersion());
        firstUpdate.setName("并发测试公司-改名");
        assertThat(companyMapper.updateById(firstUpdate)).isEqualTo(1);

        // 手里还是旧版本号，再提交一次应当被拦截
        Company staleUpdate = new Company();
        staleUpdate.setId(created.getId());
        staleUpdate.setVersion(created.getVersion());
        staleUpdate.setName("并发测试公司-再改名");
        assertThat(companyMapper.updateById(staleUpdate)).isZero();

        assertThat(companyService.require(created.getId()).getVersion()).isEqualTo(created.getVersion() + 1);
    }

    @Test
    @DisplayName("逻辑删除后查不到，同名公司可以重建")
    void shouldSoftDeleteAndAllowRecreate() {
        String name = "唯一名公司-" + UUID.randomUUID();
        Company created = companyService.create(name, "IT", new BigDecimal("10000.00"), null);

        companyService.delete(created.getId());
        assertThatThrownBy(() -> companyService.require(created.getId()))
                .isInstanceOf(CompanyNotFoundException.class);

        // 唯一索引带 where deleted = false，所以同名可以再建一次；不带条件会直接撞唯一键
        Company recreated = companyService.create(name, "IT", new BigDecimal("20000.00"), null);
        assertThat(recreated.getId()).isNotEqualTo(created.getId());
    }

    @Test
    @DisplayName("自定义分页 SQL 能正常工作（count 与分页都由插件生成）")
    void shouldPageWithCustomSql() {
        String keyword = "关键字-" + UUID.randomUUID();
        companyService.create(keyword + "-A", "IT", new BigDecimal("1.00"), null);
        companyService.create(keyword + "-B", "IT", new BigDecimal("2.00"), null);

        IPage<Company> page = companyMapper.selectPageByIndustry(Page.of(1, 10), null, keyword);

        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getRecords()).extracting(Company::getName).containsExactlyInAnyOrder(keyword + "-A", keyword + "-B");
    }

    @Test
    @DisplayName("查询不存在的公司抛 404 语义异常")
    void shouldThrowWhenMissing() {
        assertThatThrownBy(() -> companyService.require(99999999L))
                .isInstanceOf(CompanyNotFoundException.class);
    }

    @Test
    @DisplayName("局部更新只改传了的字段")
    void shouldUpdatePartially() {
        Company created = companyService.create("局部更新公司", "IT", new BigDecimal("100.00"), null);

        Company updated = companyService.update(created.getId(), null, "金融", new BigDecimal("200.00"), null);

        assertThat(updated.getIndustry()).isEqualTo("金融");
        assertThat(updated.getSalaryBudget()).isEqualByComparingTo("200.00");
        assertThat(updated.getName()).isEqualTo("局部更新公司");
    }

    @Test
    @DisplayName("列表按 id 倒序返回最新数据")
    void shouldOrderByIdDesc() {
        String industry = "顺序-" + UUID.randomUUID();
        companyService.create("顺序A", industry, new BigDecimal("1.00"), null);
        companyService.create("顺序B", industry, new BigDecimal("1.00"), null);

        List<Company> records = companyService.page(industry, null, 1, 10).records();
        assertThat(records.get(0).getId()).isGreaterThan(records.get(1).getId());
    }
}