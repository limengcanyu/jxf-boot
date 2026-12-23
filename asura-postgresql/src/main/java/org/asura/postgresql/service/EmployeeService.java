package org.asura.postgresql.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.mapper.EmployeeMapper;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.EmployeeNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 员工业务：演示"先改源、再校验目标，任一步失败整体回滚"的跨表事务。
 */
@Service
@RequiredArgsConstructor
public class EmployeeService {

    private final EmployeeMapper employeeMapper;
    private final CompanyMapper companyMapper;

    /**
     * 入职：公司不存在（或已被删除）就 404。
     *
     * <p>这里的读带 {@code FOR SHARE}：它与 {@code CompanyService.delete} 的 {@code FOR UPDATE} 互斥，
     * 于是"统计员工数 → 逻辑删除"和"检查公司存在 → 插入员工"这两对操作被排在同一个行锁上。
     * 否则会出现员工插入成功、公司同时被逻辑删除的孤儿数据（{@code deleted} 是逻辑删除，
     * 外键检查永远通过，拦不住）。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Employee hire(Long companyId, String name, BigDecimal salary) {
        Company company = companyMapper.selectOne(
                Wrappers.lambdaQuery(Company.class).eq(Company::getId, companyId).last("FOR SHARE"));
        if (company == null) {
            throw new CompanyNotFoundException(companyId);
        }
        Employee employee = new Employee();
        employee.setCompanyId(companyId);
        employee.setName(name);
        employee.setSalary(salary);
        employeeMapper.insert(employee);
        return employeeMapper.selectById(employee.getId());
    }

    public List<Employee> listByCompany(Long companyId) {
        return employeeMapper.selectList(
                Wrappers.lambdaQuery(Employee.class).eq(Employee::getCompanyId, companyId).orderByAsc(Employee::getId));
    }

    /**
     * 把员工调到另一家公司。
     *
     * <p>顺序是"先改、后校验"：先更新员工归属，再检查目标公司的薪酬预算是否装得下。
     * 预算不足时抛异常，前面那次 update 会被回滚——这正是 {@code @Transactional} 要保证的东西，
     * 测试里会重新查一次确认员工还在原公司。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Employee transfer(Long employeeId, Long targetCompanyId) {
        Employee employee = employeeMapper.selectById(employeeId);
        if (employee == null) {
            throw new EmployeeNotFoundException(employeeId);
        }
        Company target = companyMapper.selectById(targetCompanyId);
        if (target == null) {
            throw new CompanyNotFoundException(targetCompanyId);
        }

        Employee patch = new Employee();
        patch.setId(employeeId);
        patch.setVersion(employee.getVersion());
        patch.setCompanyId(targetCompanyId);
        int rows = employeeMapper.updateById(patch);
        if (rows == 0) {
            throw new OptimisticLockConflictException(employeeId, employee.getVersion());
        }

        if (target.getSalaryBudget().compareTo(employee.getSalary()) < 0) {
            // 抛出 → 事务回滚 → 上面那次 update 不生效
            throw new SalaryBudgetExceededException(targetCompanyId, target.getSalaryBudget(), employee.getSalary());
        }
        return employeeMapper.selectById(employeeId);
    }
}