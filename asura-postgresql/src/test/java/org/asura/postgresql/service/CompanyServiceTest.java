package org.asura.postgresql.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.mockito.ArgumentCaptor;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.postgresql.config.AsuraDataProperties;
import org.asura.postgresql.domain.Address;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.domain.IndustryStat;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.mapper.EmployeeMapper;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.postgresql.web.PageResult;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 公司业务的<b>分支与守卫</b>。
 *
 * <p>真实 SQL 行为（逻辑删除、jsonb、ON CONFLICT）由 {@code CompanyCrudIT} 在 PostgreSQL 18 容器里验证；
 * 这里只钉住"什么时候抛哪个异常"和"参数怎么夹取"——这些不依赖数据库，也不该依赖。
 */
class CompanyServiceTest {

    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final AsuraDataProperties properties = new AsuraDataProperties(100, "tenant_default");

    private final CompanyService service = new CompanyService(companyMapper, employeeMapper, properties);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new Configuration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Company.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Employee.class);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    private static Company company(Long id, Integer version) {
        Company company = new Company();
        company.setId(id);
        company.setName("公司" + id);
        company.setIndustry("软件");
        company.setSalaryBudget(new BigDecimal("100000.00"));
        company.setVersion(version);
        return company;
    }

    @Test
    @DisplayName("create：insert 回填 id 后重新查一次，返回数据库默认值（version/createdAt）")
    void createReturnsPersistedRow() {
        AtomicReference<Company> inserted = new AtomicReference<>();
        when(companyMapper.insert(any(Company.class))).thenAnswer(inv -> {
            Company c = inv.getArgument(0);
            c.setId(7L);
            inserted.set(c);
            return 1;
        });
        when(companyMapper.selectById(7L)).thenReturn(company(7L, 0));
        Address address = new Address("杭州", "西湖区", "文三路 1 号");

        Company created = service.create("阿斯", "软件", new BigDecimal("100000.00"), address);

        assertThat(created.getId()).isEqualTo(7L);
        assertThat(created.getVersion()).isZero();
        // 四个 setter 必须逐个断言：只断言返回值时，删掉任何一个都不会红（返回值来自 selectById）
        assertThat(inserted.get().getName()).isEqualTo("阿斯");
        assertThat(inserted.get().getIndustry()).isEqualTo("软件");
        assertThat(inserted.get().getSalaryBudget()).isEqualByComparingTo("100000.00");
        assertThat(inserted.get().getAddress()).isEqualTo(address);
    }

    @Test
    @DisplayName("require：查不到抛 CompanyNotFoundException")
    void requireMissing() {
        when(companyMapper.selectById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service.require(99L))
                .isInstanceOf(CompanyNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("page：size 夹到 1..pageMaxLimit，page 最小 1，空白条件转 null")
    void pageClampsAndNormalizes() {
        AtomicReference<IPage<Company>> pageRef = new AtomicReference<>();
        AtomicReference<String> industryRef = new AtomicReference<>("x");
        AtomicReference<String> keywordRef = new AtomicReference<>("x");
        when(companyMapper.selectPageByIndustry(any(IPage.class), any(), any())).thenAnswer(inv -> {
            pageRef.set(inv.getArgument(0));
            industryRef.set(inv.getArgument(1));
            keywordRef.set(inv.getArgument(2));
            Page<Company> result = new Page<>(1, 1);
            result.setRecords(List.of(company(1L, 0)));
            result.setTotal(1);
            return result;
        });

        PageResult<Company> result = service.page("  ", "", 0, 0);

        assertThat(pageRef.get().getCurrent()).isEqualTo(1);
        assertThat(pageRef.get().getSize()).isEqualTo(1);
        assertThat(industryRef.get()).isNull();
        assertThat(keywordRef.get()).isNull();
        assertThat(result.records()).hasSize(1);
        assertThat(result.total()).isEqualTo(1);
    }

    @Test
    @DisplayName("page：size 超过上限被截断到 pageMaxLimit")
    void pageCapsSize() {
        AtomicReference<IPage<Company>> pageRef = new AtomicReference<>();
        when(companyMapper.selectPageByIndustry(any(IPage.class), isNull(), isNull())).thenAnswer(inv -> {
            pageRef.set(inv.getArgument(0));
            return new Page<Company>(1, 1);
        });

        service.page(null, null, 2, 999_999);

        assertThat(pageRef.get().getCurrent()).isEqualTo(2);
        assertThat(pageRef.get().getSize()).isEqualTo(100);
    }

    @Test
    @DisplayName("update：四个字段都给了就都进 patch——只测 null 分支时，删掉任一 setter 都不会红")
    void updatePatchesAllProvidedFields() {
        when(companyMapper.selectById(1L)).thenReturn(company(1L, 3), company(1L, 4));
        AtomicReference<Company> patchRef = new AtomicReference<>();
        when(companyMapper.updateById(any(Company.class))).thenAnswer(inv -> {
            patchRef.set(inv.getArgument(0));
            return 1;
        });
        Address address = new Address("宁波", "鄞州区", "宁穿路 2 号");

        service.update(1L, "新名字", "制造业", new BigDecimal("200000.00"), address);

        assertThat(patchRef.get().getName()).isEqualTo("新名字");
        assertThat(patchRef.get().getIndustry()).isEqualTo("制造业");
        assertThat(patchRef.get().getSalaryBudget()).isEqualByComparingTo("200000.00");
        assertThat(patchRef.get().getAddress()).isEqualTo(address);
    }

    @Test
    @DisplayName("update：影响行数为 0 → 乐观锁冲突（不是静默成功）")
    void updateConflict() {
        when(companyMapper.selectById(1L)).thenReturn(company(1L, 3));
        when(companyMapper.updateById(any(Company.class))).thenReturn(0);

        assertThatThrownBy(() -> service.update(1L, "新名字", null, null, null))
                .isInstanceOf(OptimisticLockConflictException.class)
                .hasMessageContaining("3");

        // 冲突时只查过一次（require），不会为了回显再查
        verify(companyMapper, org.mockito.Mockito.times(1)).selectById(1L);
    }

    @Test
    @DisplayName("update：只把非 null 字段塞进 patch，version 取当前值")
    void updatePatchesOnlyProvidedFields() {
        // require 读 version=3，更新后回显 version=4 —— 必须按顺序返回，不能两次 thenReturn 覆盖
        when(companyMapper.selectById(1L)).thenReturn(company(1L, 3), company(1L, 4));
        AtomicReference<Company> patchRef = new AtomicReference<>();
        when(companyMapper.updateById(any(Company.class))).thenAnswer(inv -> {
            patchRef.set(inv.getArgument(0));
            return 1;
        });

        Company updated = service.update(1L, "新名字", null, null, null);

        assertThat(patchRef.get().getId()).isEqualTo(1L);
        assertThat(patchRef.get().getVersion()).isEqualTo(3);
        assertThat(patchRef.get().getName()).isEqualTo("新名字");
        assertThat(patchRef.get().getIndustry()).isNull();
        assertThat(patchRef.get().getSalaryBudget()).isNull();
        assertThat(updated.getVersion()).isEqualTo(4);
    }

    @Test
    @DisplayName("delete：还有员工时 409，且不执行删除")
    void deleteRejectsCompanyWithEmployees() {
        when(companyMapper.selectOne(any())).thenReturn(company(1L, 0));
        when(employeeMapper.selectCount(any())).thenReturn(3L);

        assertThatThrownBy(() -> service.delete(1L))
                .isInstanceOf(CompanyHasEmployeesException.class)
                .hasMessageContaining("3");

        verify(companyMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("delete：公司不存在时 404，不统计也不删")
    void deleteMissingCompany() {
        when(companyMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.delete(404L))
                .isInstanceOf(CompanyNotFoundException.class)
                .hasMessageContaining("404");

        verify(employeeMapper, never()).selectCount(any());
        verify(companyMapper, never()).deleteById(any(Long.class));
    }

    @Test
    @DisplayName("delete：没有员工才删")
    void deleteWithoutEmployees() {
        when(companyMapper.selectOne(any())).thenReturn(company(1L, 0));
        when(employeeMapper.selectCount(any())).thenReturn(0L);
        when(companyMapper.deleteById(1L)).thenReturn(1);

        service.delete(1L);

        verify(companyMapper).deleteById(1L);
    }

    /**
     * 逻辑删除下外键拦不住"员工挂在已删除公司下"：{@code deleteById} 只是 UPDATE，公司行还在。
     * 唯一能拦住的做法是统计员工之前先锁住公司行，与 {@code EmployeeService.hire} 的 FOR SHARE 互斥。
     */
    @Test
    @DisplayName("delete：统计员工之前先对该公司行加 FOR UPDATE")
    void deleteLocksTheCompanyRowBeforeCountingEmployees() {
        when(companyMapper.selectOne(any())).thenReturn(company(1L, 0));
        when(employeeMapper.selectCount(any())).thenReturn(0L);
        when(companyMapper.deleteById(1L)).thenReturn(1);

        service.delete(1L);

        ArgumentCaptor<Wrapper<Company>> captor = ArgumentCaptor.captor();
        verify(companyMapper).selectOne(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).containsIgnoringCase("FOR UPDATE");
    }

    @Test
    @DisplayName("importBatch：没有租户上下文直接拒绝，避免写到别人的租户下")
    void importRequiresTenant() {
        assertThatThrownBy(() -> service.importBatch(List.of(company(null, null))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("租户上下文缺失");

        verify(companyMapper, never()).insertIgnoreOnConflict(any(Company.class));
    }

    @Test
    @DisplayName("importBatch：逐条设置 tenantId，返回真正插入的条数（冲突的计 0）")
    void importCountsOnlyInsertedRows() {
        TenantContext.set("tenant_a");
        AtomicReference<Company> first = new AtomicReference<>();
        when(companyMapper.insertIgnoreOnConflict(any(Company.class))).thenAnswer(inv -> {
            Company c = inv.getArgument(0);
            if (first.get() == null) {
                first.set(c);
                return 1;
            }
            return 0;
        });

        int inserted = service.importBatch(List.of(company(null, null), company(null, null)));

        assertThat(inserted).isEqualTo(1);
        assertThat(first.get().getTenantId()).isEqualTo("tenant_a");
    }

    @Test
    @DisplayName("page：有值的 industry/keyword 原样透传（不是一律置 null）")
    void pagePassesProvidedConditions() {
        AtomicReference<String> industryRef = new AtomicReference<>();
        AtomicReference<String> keywordRef = new AtomicReference<>();
        when(companyMapper.selectPageByIndustry(any(IPage.class), any(), any())).thenAnswer(inv -> {
            industryRef.set(inv.getArgument(1));
            keywordRef.set(inv.getArgument(2));
            return new Page<Company>(1, 10);
        });

        service.page("软件", "阿里", 1, 10);

        assertThat(industryRef.get()).isEqualTo("软件");
        assertThat(keywordRef.get()).isEqualTo("阿里");
    }

    @Test
    @DisplayName("page：keyword 里的 LIKE 元字符在进 mapper 前被转义，搜 % 不会退化成全表扫描")
    void pageEscapesLikeWildcards() {
        AtomicReference<String> keywordRef = new AtomicReference<>();
        when(companyMapper.selectPageByIndustry(any(IPage.class), any(), any())).thenAnswer(inv -> {
            keywordRef.set(inv.getArgument(2));
            return new Page<Company>(1, 10);
        });

        service.page(null, "100%_A", 1, 10);

        assertThat(keywordRef.get()).isEqualTo("100\\%\\_A");
    }

    @Test
    @DisplayName("统计与计数直接透传 mapper")
    void statsAndCounts() {
        when(companyMapper.statsByIndustry()).thenReturn(List.of(new IndustryStat("软件", 2L, new BigDecimal("1"), new BigDecimal("2"))));
        when(companyMapper.countByCity("杭州")).thenReturn(5L);
        when(employeeMapper.selectCount(any())).thenReturn(4L);

        assertThat(service.statsByIndustry()).hasSize(1);
        assertThat(service.countByCity("杭州")).isEqualTo(5L);
        assertThat(service.countEmployees(1L)).isEqualTo(4L);
    }

    @Test
    @DisplayName("countEmployees 把 companyId 作为条件传下去（不能统计成全表）")
    void countEmployeesUsesCompanyId() {
        AtomicReference<Object> wrapperRef = new AtomicReference<>();
        when(employeeMapper.selectCount(any())).thenAnswer(inv -> {
            wrapperRef.set(inv.getArgument(0));
            return 2L;
        });

        assertThat(service.countEmployees(9L)).isEqualTo(2L);

        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapperRef.get();
        // MP 3.5.9+ 参数表是懒解析的，先取 SQL 片段再断言
        assertThat(wrapper.getSqlSegment()).contains("companyId");
        assertThat(wrapper.getParamNameValuePairs()).containsValue(9L);
    }
}