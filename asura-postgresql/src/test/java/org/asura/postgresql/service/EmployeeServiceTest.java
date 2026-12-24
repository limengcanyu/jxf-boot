package org.asura.postgresql.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.EmployeeNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.mapper.EmployeeMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 员工业务：跨表事务的<b>失败顺序</b>。
 *
 * <p>"先改员工、再校验预算"这一段，单测能确认的是：校验失败时确实抛了异常、
 * 且没有继续往下写。真回滚（重新查库还在原公司）由 {@code EmployeeTransactionIT}
 * 在 PostgreSQL 18 上验证。
 */
class EmployeeServiceTest {

    private final EmployeeMapper employeeMapper = mock(EmployeeMapper.class);
    private final CompanyMapper companyMapper = mock(CompanyMapper.class);
    private final EmployeeService service = new EmployeeService(employeeMapper, companyMapper);

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new Configuration(), "");
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Company.class);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(assistant, Employee.class);
    }

    private static Employee employee(Long id, Long companyId, String salary, Integer version) {
        Employee e = new Employee();
        e.setId(id);
        e.setCompanyId(companyId);
        e.setName("张三");
        e.setSalary(new BigDecimal(salary));
        e.setVersion(version);
        return e;
    }

    private static Company company(Long id, String budget) {
        Company c = new Company();
        c.setId(id);
        c.setName("公司" + id);
        c.setSalaryBudget(new BigDecimal(budget));
        return c;
    }

    @Test
    @DisplayName("hire：公司不存在 → 404 语义，不插员工")
    void hireRequiresCompany() {
        when(companyMapper.selectOne(any())).thenReturn(null);

        assertThatThrownBy(() -> service.hire(5L, "张三", new BigDecimal("10000")))
                .isInstanceOf(CompanyNotFoundException.class);

        verify(employeeMapper, never()).insert(any(Employee.class));
    }

    @Test
    @DisplayName("hire：插入后回查一次，返回带数据库默认值的员工")
    void hireReturnsPersistedRow() {
        when(companyMapper.selectOne(any())).thenReturn(company(5L, "100000"));
        AtomicReference<Employee> inserted = new AtomicReference<>();
        when(employeeMapper.insert(any(Employee.class))).thenAnswer(inv -> {
            Employee e = inv.getArgument(0);
            e.setId(11L);
            inserted.set(e);
            return 1;
        });
        when(employeeMapper.selectById(11L)).thenReturn(employee(11L, 5L, "10000", 0));

        Employee hired = service.hire(5L, "张三", new BigDecimal("10000"));

        assertThat(hired.getId()).isEqualTo(11L);
        assertThat(hired.getCompanyId()).isEqualTo(5L);
        // 返回值是回查出来的那一行，插进去的对象没人看——三个 setter 必须逐个断言
        assertThat(inserted.get().getCompanyId()).isEqualTo(5L);
        assertThat(inserted.get().getName()).isEqualTo("张三");
        assertThat(inserted.get().getSalary()).isEqualByComparingTo("10000");
    }

    /**
     * 与 {@code CompanyService.delete} 的 FOR UPDATE 互斥：没有这把锁，hire 的"公司存在"判断
     * 可能读到删除前快照，插入成功后公司已被逻辑删除，员工就成了孤儿数据。
     */
    @Test
    @DisplayName("hire：读公司时带 FOR SHARE，与删除方的 FOR UPDATE 互斥")
    void hireLocksTheCompanyRowForShare() {
        when(companyMapper.selectOne(any())).thenReturn(company(5L, "100000"));
        when(employeeMapper.insert(any(Employee.class))).thenReturn(1);
        when(employeeMapper.selectById(any())).thenReturn(employee(11L, 5L, "10000", 0));

        service.hire(5L, "张三", new BigDecimal("10000"));

        ArgumentCaptor<Wrapper<Company>> captor = ArgumentCaptor.captor();
        verify(companyMapper).selectOne(captor.capture());
        assertThat(captor.getValue().getSqlSegment()).containsIgnoringCase("FOR SHARE");
    }

    @Test
    @DisplayName("listByCompany：按 companyId 过滤、按 id 升序（顺序稳定才能断言）")
    void listByCompany() {
        AtomicReference<Object> wrapperRef = new AtomicReference<>();
        when(employeeMapper.selectList(any())).thenAnswer(inv -> {
            wrapperRef.set(inv.getArgument(0));
            return List.of(employee(1L, 5L, "10000", 0));
        });

        assertThat(service.listByCompany(5L)).hasSize(1);

        com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?> wrapper =
                (com.baomidou.mybatisplus.core.conditions.AbstractWrapper<?, ?, ?>) wrapperRef.get();
        assertThat(wrapper.getSqlSegment()).contains("companyId").contains("ORDER BY");
        assertThat(wrapper.getParamNameValuePairs()).containsValue(5L);
    }

    @Test
    @DisplayName("transfer：员工不存在 → 404，不查目标公司")
    void transferMissingEmployee() {
        when(employeeMapper.selectById(1L)).thenReturn(null);

        assertThatThrownBy(() -> service.transfer(1L, 2L))
                .isInstanceOf(EmployeeNotFoundException.class);

        verify(companyMapper, never()).selectById(any(Long.class));
    }

    @Test
    @DisplayName("transfer：目标公司不存在 → 404，不更新员工")
    void transferMissingTarget() {
        when(employeeMapper.selectById(1L)).thenReturn(employee(1L, 10L, "10000", 0));
        when(companyMapper.selectById(2L)).thenReturn(null);

        assertThatThrownBy(() -> service.transfer(1L, 2L))
                .isInstanceOf(CompanyNotFoundException.class);

        verify(employeeMapper, never()).updateById(any(Employee.class));
    }

    @Test
    @DisplayName("transfer：乐观锁冲突（影响行数 0）→ 409，不再校验预算")
    void transferOptimisticConflict() {
        when(employeeMapper.selectById(1L)).thenReturn(employee(1L, 10L, "10000", 3));
        when(companyMapper.selectById(2L)).thenReturn(company(2L, "100000"));
        when(employeeMapper.updateById(any(Employee.class))).thenReturn(0);

        assertThatThrownBy(() -> service.transfer(1L, 2L))
                .isInstanceOf(OptimisticLockConflictException.class)
                .hasMessageContaining("3");
    }

    @Test
    @DisplayName("transfer：目标预算装不下 → 抛 SalaryBudgetExceededException（先改后校验，靠事务回滚）")
    void transferRejectsWhenBudgetTooLow() {
        when(employeeMapper.selectById(1L)).thenReturn(employee(1L, 10L, "30000", 0));
        when(companyMapper.selectById(2L)).thenReturn(company(2L, "20000.00"));
        when(employeeMapper.updateById(any(Employee.class))).thenReturn(1);

        assertThatThrownBy(() -> service.transfer(1L, 2L))
                .isInstanceOf(SalaryBudgetExceededException.class)
                .hasMessageContaining("20000").hasMessageContaining("30000");

        // 关键：update 已经执行过（所以必须有事务），校验失败才回滚
        verify(employeeMapper).updateById(any(Employee.class));
    }

    @Test
    @DisplayName("transfer：预算刚好等于薪资时允许调动（不是“必须大于”）")
    void transferAllowsExactBudget() {
        // 先读原记录（version=0），更新后回显新公司（version=1）
        when(employeeMapper.selectById(1L)).thenReturn(employee(1L, 10L, "30000", 0), employee(1L, 2L, "30000", 1));
        when(companyMapper.selectById(2L)).thenReturn(company(2L, "30000.00"));
        AtomicReference<Employee> patch = new AtomicReference<>();
        when(employeeMapper.updateById(any(Employee.class))).thenAnswer(inv -> {
            patch.set(inv.getArgument(0));
            return 1;
        });

        Employee moved = service.transfer(1L, 2L);

        assertThat(patch.get().getId()).as("patch 必须带 id，否则 updateById 会打成全表更新").isEqualTo(1L);
        assertThat(patch.get().getCompanyId()).isEqualTo(2L);
        assertThat(patch.get().getVersion()).isZero();
        assertThat(moved.getCompanyId()).isEqualTo(2L);
    }
}