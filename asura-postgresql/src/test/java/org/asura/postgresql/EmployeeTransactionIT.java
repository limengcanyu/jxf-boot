package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.UUID;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.service.exception.CompanyHasEmployeesException;
import org.asura.postgresql.service.exception.CompanyNotFoundException;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.service.EmployeeService;
import org.asura.postgresql.service.exception.SalaryBudgetExceededException;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.test.container.AbstractPostgresIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 跨表事务：失败时必须整体回滚，不能留下"员工已调走但目标公司不存在"的中间状态。
 */
@SpringBootTest
class EmployeeTransactionIT extends AbstractPostgresIntegrationTest {

    @Autowired
    private CompanyService companyService;

    @Autowired
    private EmployeeService employeeService;

    @BeforeEach
    void bindTenant() {
        TenantContext.set("tenant_emp");
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("公司下有员工时删除被拒绝，公司仍然存在")
    void shouldRejectDeleteWhenEmployeesExist() {
        Company company = companyService.create("有员工公司-" + UUID.randomUUID(), "IT",
                new BigDecimal("1000.00"), null);
        employeeService.hire(company.getId(), "张三", new BigDecimal("100.00"));

        assertThatThrownBy(() -> companyService.delete(company.getId()))
                .isInstanceOf(CompanyHasEmployeesException.class)
                .hasMessageContaining("1 名员工");

        assertThat(companyService.require(company.getId())).isNotNull();
        assertThat(companyService.countEmployees(company.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("目标公司预算不足时整体回滚，员工留在原公司")
    void shouldRollbackTransferWhenBudgetExceeded() {
        Company source = companyService.create("原公司-" + UUID.randomUUID(), "IT", new BigDecimal("100000.00"), null);
        // 目标公司预算只够 100，员工要 800
        Company target = companyService.create("穷公司-" + UUID.randomUUID(), "IT", new BigDecimal("100.00"), null);
        Employee employee = employeeService.hire(source.getId(), "赵六", new BigDecimal("800.00"));

        assertThatThrownBy(() -> employeeService.transfer(employee.getId(), target.getId()))
                .isInstanceOf(SalaryBudgetExceededException.class)
                .hasMessageContaining("预算不足");

        // 关键断言：员工没有被调走（update 已执行过，靠事务回滚撤销）
        assertThat(employeeService.listByCompany(source.getId()))
                .extracting(Employee::getId)
                .containsExactly(employee.getId());
        assertThat(employeeService.listByCompany(target.getId())).isEmpty();
    }

    @Test
    @DisplayName("目标公司不存在时直接 404，不做任何写入")
    void shouldRejectTransferToMissingCompany() {
        Company source = companyService.create("原公司-" + UUID.randomUUID(), "IT", new BigDecimal("1000.00"), null);
        Employee employee = employeeService.hire(source.getId(), "李四", new BigDecimal("200.00"));

        assertThatThrownBy(() -> employeeService.transfer(employee.getId(), 99999999L))
                .isInstanceOf(CompanyNotFoundException.class);

        assertThat(employeeService.listByCompany(source.getId()))
                .extracting(Employee::getId)
                .containsExactly(employee.getId());
    }

    @Test
    @DisplayName("调动成功后员工归属目标公司，原公司不再持有")
    void shouldTransferEmployee() {
        Company source = companyService.create("调出公司-" + UUID.randomUUID(), "IT", new BigDecimal("1000.00"), null);
        Company target = companyService.create("调入公司-" + UUID.randomUUID(), "IT", new BigDecimal("1000.00"), null);
        Employee employee = employeeService.hire(source.getId(), "王五", new BigDecimal("300.00"));

        Employee moved = employeeService.transfer(employee.getId(), target.getId());

        assertThat(moved.getCompanyId()).isEqualTo(target.getId());
        assertThat(employeeService.listByCompany(source.getId())).isEmpty();
        assertThat(employeeService.listByCompany(target.getId())).extracting(Employee::getId)
                .containsExactly(employee.getId());
    }
}