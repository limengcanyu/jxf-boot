package org.asura.postgresql.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.mapper.EmployeeMapper;
import org.asura.postgresql.service.exception.CompanyNotFoundException;
import org.asura.postgresql.service.exception.EmployeeNotFoundException;
import org.asura.postgresql.service.exception.OptimisticLockConflictException;
import org.asura.postgresql.service.exception.SalaryBudgetExceededException;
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

    @Transactional(rollbackFor = Exception.class)
    public Employee hire(Long companyId, String name, BigDecimal salary) {
        if (companyMapper.selectById(companyId) == null) {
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