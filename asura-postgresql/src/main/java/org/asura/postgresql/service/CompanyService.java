package org.asura.postgresql.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.asura.postgresql.config.AsuraDataProperties;
import org.asura.postgresql.domain.Address;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.domain.IndustryStat;
import org.asura.postgresql.mapper.CompanyMapper;
import org.asura.postgresql.mapper.EmployeeMapper;
import org.asura.postgresql.web.PageResult;
import org.asura.postgresql.tenant.TenantContext;
import org.asura.postgresql.utils.LikePatterns;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 公司业务。
 *
 * <p>所有方法都依赖租户插件自动补条件，因此<b>不要</b>在这里手写 {@code tenant_id = ?}；
 * 唯一需要手写的是 {@link #importBatch} 里走 {@code @InterceptorIgnore} 的那条 SQL。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompanyService {

    private final CompanyMapper companyMapper;
    private final EmployeeMapper employeeMapper;
    private final AsuraDataProperties properties;

    @Transactional(rollbackFor = Exception.class)
    public Company create(String name, String industry, BigDecimal salaryBudget, Address address) {
        Company company = new Company();
        company.setName(name);
        company.setIndustry(industry);
        company.setSalaryBudget(salaryBudget);
        company.setAddress(address);
        companyMapper.insert(company);
        // insert 后 id 已回填（identity），这里再查一次是为了拿到 version/createdAt 等数据库默认值
        return require(company.getId());
    }

    public Company require(Long id) {
        Company company = companyMapper.selectById(id);
        if (company == null) {
            throw new CompanyNotFoundException(id);
        }
        return company;
    }

    /**
     * 与 {@link #require(Long)} 同一个语义，额外对该公司行加 {@code FOR UPDATE} 行锁。
     *
     * <p>只给"读完之后要据此做写决策"的路径用（目前是删除）；普通查询不要带锁，否则并发度白掉。</p>
     */
    private Company requireForUpdate(Long id) {
        Company company = companyMapper.selectOne(
                Wrappers.lambdaQuery(Company.class).eq(Company::getId, id).last("FOR UPDATE"));
        if (company == null) {
            throw new CompanyNotFoundException(id);
        }
        return company;
    }

    public PageResult<Company> page(String industry, String keyword, long page, long size) {
        long safeSize = Math.min(Math.max(size, 1), properties.pageMaxLimit());
        Page<Company> pageParam = Page.of(Math.max(page, 1), safeSize);
        IPage<Company> result = companyMapper.selectPageByIndustry(
                pageParam,
                StringUtils.hasText(industry) ? industry : null,
                // 用户输入里的 % 和 _ 必须转义：不转的话搜一个 "%" 会把全表捞回来（配合 SQL 里的 escape '\\'）
                StringUtils.hasText(keyword) ? LikePatterns.escape(keyword) : null);
        return PageResult.of(result.getRecords(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 局部更新：参数为 null 的字段不参与更新。
     *
     * <p>乐观锁的写法：先读一次拿到 version，把它塞进待更新对象，MyBatis-Plus 会拼
     * {@code where id = ? and version = ?} 并把版本 +1；影响行数为 0 说明期间被人改过。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public Company update(Long id, String name, String industry, BigDecimal salaryBudget, Address address) {
        Company current = require(id);

        Company patch = new Company();
        patch.setId(id);
        patch.setVersion(current.getVersion());
        patch.setName(name);
        patch.setIndustry(industry);
        patch.setSalaryBudget(salaryBudget);
        patch.setAddress(address);

        int rows = companyMapper.updateById(patch);
        if (rows == 0) {
            throw new OptimisticLockConflictException(id, current.getVersion());
        }
        return require(id);
    }

    /**
     * 删除公司：有员工就拒绝。
     *
     * <p><b>外键拦不住这件事</b>：{@code deleted} 上有 {@code @TableLogic}，{@code deleteById} 发的是一条
     * {@code UPDATE ... SET deleted = true}，公司行一直在，{@code employee.company_id} 的外键检查永远通过。
     * 所以"统计员工数"与"并发插入员工"之间必须自己串行化：这里先 {@code SELECT ... FOR UPDATE} 锁住公司行，
     * {@code EmployeeService.hire} 用 {@code FOR SHARE} 读同一行，两者互斥——hire 先提交则统计能看到员工（409），
     * delete 先提交则 hire 的锁定读再也看不到这一行（404）。不这么做就会出现"员工挂在已删除公司下"的孤儿数据。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        // 锁定读：等价于 require(id)，但同时持有行锁直到事务结束
        requireForUpdate(id);
        long employees = employeeMapper.selectCount(
                Wrappers.lambdaQuery(Employee.class).eq(Employee::getCompanyId, id));
        if (employees > 0) {
            throw new CompanyHasEmployeesException(id, employees);
        }
        companyMapper.deleteById(id);
    }

    public List<IndustryStat> statsByIndustry() {
        return companyMapper.statsByIndustry();
    }

    public long countByCity(String city) {
        return companyMapper.countByCity(city);
    }

    /**
     * 幂等批量导入：重复导入同一批数据不会报唯一键冲突，返回真正插入的条数。
     *
     * <p>走的是 {@code @InterceptorIgnore} 的自定义 SQL，所以 tenant_id 要自己塞进去。</p>
     */
    @Transactional(rollbackFor = Exception.class)
    public int importBatch(List<Company> companies) {
        String tenantId = TenantContext.require();
        int inserted = 0;
        for (Company company : companies) {
            company.setTenantId(tenantId);
            inserted += companyMapper.insertIgnoreOnConflict(company);
        }
        log.info("租户 {} 批量导入公司 {} 条，实际新增 {} 条", tenantId, companies.size(), inserted);
        return inserted;
    }

    public long countEmployees(Long companyId) {
        return employeeMapper.selectCount(Wrappers.lambdaQuery(Employee.class).eq(Employee::getCompanyId, companyId));
    }
}