package org.asura.postgresql;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.service.EmployeeService;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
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

    @Autowired
    private DataSource dataSource;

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

    /**
     * 并发方向一：删除方先提交，入职方必须看到"公司已删除"。
     *
     * <p>这里用一条未提交的 {@code UPDATE company SET deleted = true}（模拟 {@code CompanyService.delete}
     * 里那条 {@code deleteById} 发出的 SQL）占住公司行，再从另一个线程调 {@code hire}。
     * {@code hire} 的锁定读是 {@code FOR SHARE}，与 {@code FOR NO KEY UPDATE} 互斥：它会等删除方提交，
     * 提交后重新按 {@code deleted = false} 判定，于是抛 404。
     * 换成普通 {@code selectById}（不带锁）时读的是旧快照，插入也不会被挡住（普通 UPDATE 拿的是
     * {@code FOR NO KEY UPDATE}，和插入时外键要的 {@code FOR KEY SHARE} 不冲突），
     * 员工就挂到了已逻辑删除的公司下——这条用例正是那个孤儿数据的守门人。</p>
     */
    @Test
    @DisplayName("删除方先提交：hire 必须 404，而不是把员工挂到已删除公司下")
    void shouldRejectHireWhenDeleteCommitsFirst() throws Exception {
        Company company = companyService.create("并发删除-" + UUID.randomUUID(), "IT",
                new BigDecimal("1000.00"), null);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection deleting = dataSource.getConnection()) {
            deleting.setAutoCommit(false);
            try (PreparedStatement statement = deleting.prepareStatement(
                    "UPDATE company SET deleted = true WHERE id = ?")) {
                statement.setLong(1, company.getId());
                statement.executeUpdate();
            }

            Future<Employee> hiring = pool.submit(() -> hireOnOwnThread(company.getId()));

            Thread.sleep(300);
            assertThat(hiring.isDone()).as("hire 的 FOR SHARE 应该等删除方的事务结束").isFalse();

            deleting.commit();
            assertThatThrownBy(() -> hiring.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(CompanyNotFoundException.class);
        } finally {
            pool.shutdownNow();
        }
        assertThat(companyService.countEmployees(company.getId())).isZero();
    }

    /**
     * 并发方向二：入职方先提交，删除方统计员工数时必须看到它。
     *
     * <p>未提交的事务里 {@code FOR SHARE} 锁住公司行并插入员工，另一个线程调 {@code delete}：
     * {@code delete} 的 {@code FOR UPDATE} 与那把共享锁互斥，等入职方提交后才去数员工，于是看到 1 个 → 409。
     * 不带这把锁时统计发生在等待之前（看到 0），等到锁释放后照样把公司逻辑删除——
     * 员工就留在了已删除的公司下。</p>
     */
    @Test
    @DisplayName("入职方先提交：delete 统计到这名员工并 409")
    void shouldRejectDeleteWhenHireCommitsFirst() throws Exception {
        Company company = companyService.create("并发入职-" + UUID.randomUUID(), "IT",
                new BigDecimal("1000.00"), null);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection hiring = dataSource.getConnection()) {
            hiring.setAutoCommit(false);
            try (PreparedStatement lock = hiring.prepareStatement(
                    "SELECT id FROM company WHERE id = ? FOR SHARE")) {
                lock.setLong(1, company.getId());
                lock.executeQuery().close();
            }
            try (PreparedStatement insert = hiring.prepareStatement(
                    "INSERT INTO employee (tenant_id, company_id, name, salary) VALUES (?, ?, ?, ?)")) {
                insert.setString(1, "tenant_emp");
                insert.setLong(2, company.getId());
                insert.setString(3, "并发入职");
                insert.setBigDecimal(4, new BigDecimal("10.00"));
                insert.executeUpdate();
            }

            Future<?> deleting = pool.submit(() -> deleteOnOwnThread(company.getId()));

            Thread.sleep(300);
            hiring.commit();

            assertThatThrownBy(() -> deleting.get(10, TimeUnit.SECONDS))
                    .hasCauseInstanceOf(CompanyHasEmployeesException.class);
        } finally {
            pool.shutdownNow();
        }
        assertThat(companyService.require(company.getId())).isNotNull();
    }

    /** 租户是 ThreadLocal：换线程必须自己再设一次，否则会以默认租户去查（那会直接 404）。 */
    private Employee hireOnOwnThread(Long companyId) {
        TenantContext.set("tenant_emp");
        try {
            return employeeService.hire(companyId, "并发入职", new BigDecimal("10.00"));
        } finally {
            TenantContext.clear();
        }
    }

    private void deleteOnOwnThread(Long companyId) {
        TenantContext.set("tenant_emp");
        try {
            companyService.delete(companyId);
        } finally {
            TenantContext.clear();
        }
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