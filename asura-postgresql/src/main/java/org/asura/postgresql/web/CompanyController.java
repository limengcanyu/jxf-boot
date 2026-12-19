package org.asura.postgresql.web;

import jakarta.validation.Valid;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.IndustryStat;
import org.asura.postgresql.service.CompanyService;
import org.asura.postgresql.web.dto.CreateCompanyRequest;
import org.asura.postgresql.web.dto.UpdateCompanyRequest;
import org.asura.postgresql.web.PageResult;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公司接口。租户由请求头 {@code X-Tenant-Id} 决定，不用在 URL 里传。
 */
@RestController
@RequestMapping("/companies")
@RequiredArgsConstructor
public class CompanyController {

    private final CompanyService companyService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Company create(@Valid @RequestBody CreateCompanyRequest request) {
        return companyService.create(
                request.name(), request.industry(), request.salaryBudget(), request.address());
    }

    @GetMapping("/{id}")
    public Company get(@PathVariable Long id) {
        return companyService.require(id);
    }

    @GetMapping
    public PageResult<Company> page(@RequestParam(required = false) String industry,
                                    @RequestParam(required = false) String keyword,
                                    @RequestParam(defaultValue = "1") long page,
                                    @RequestParam(defaultValue = "10") long size) {
        return companyService.page(industry, keyword, page, size);
    }

    @PutMapping("/{id}")
    public Company update(@PathVariable Long id, @Valid @RequestBody UpdateCompanyRequest request) {
        return companyService.update(
                id, request.name(), request.industry(), request.salaryBudget(), request.address());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        companyService.delete(id);
    }

    /** 按行业聚合：公司数、平均薪酬、薪酬总额。 */
    @GetMapping("/stats")
    public List<IndustryStat> stats() {
        return companyService.statsByIndustry();
    }

    /** 按 jsonb 地址里的城市计数。 */
    @GetMapping("/city/{city}/count")
    public long countByCity(@PathVariable String city) {
        return companyService.countByCity(city);
    }

    /**
     * 幂等导入：同一批数据重复提交只插入一次。
     *
     * <p>参数类型必须写成 {@code List<@Valid CreateCompanyRequest>}：只写 {@code @Valid List<...>}
     * 时 Bean Validation 只校验 List 本身（没有任何约束），<b>不会</b>级联到元素，
     * 空名称、超长名称会一路进到数据库——要么插入脏数据，要么撞库约束变成 500。</p>
     *
     * @return 实际新增条数
     */
    @PostMapping("/batch")
    public ImportResult importBatch(@Valid @RequestBody List<@Valid CreateCompanyRequest> requests) {
        List<Company> companies = new ArrayList<>(requests.size());
        for (CreateCompanyRequest request : requests) {
            Company company = new Company();
            company.setName(request.name());
            company.setIndustry(request.industry());
            company.setSalaryBudget(request.salaryBudget());
            company.setAddress(request.address());
            companies.add(company);
        }
        return new ImportResult(companyService.importBatch(companies));
    }

    /**
     * 导入结果。
     *
     * @param inserted 实际新增条数（重复的会被忽略）
     */
    public record ImportResult(int inserted) {
    }
}