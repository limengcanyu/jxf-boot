package org.asura.postgresql.web;

import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.service.EmployeeService;
import org.asura.postgresql.web.dto.CreateEmployeeRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 员工接口，用来演示跨表事务。
 */
@RestController
@RequestMapping("/employees")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeService employeeService;

    @PostMapping("/companies/{companyId}")
    @ResponseStatus(HttpStatus.CREATED)
    public Employee hire(@PathVariable Long companyId, @Valid @RequestBody CreateEmployeeRequest request) {
        return employeeService.hire(companyId, request.name(), request.salary());
    }

    @GetMapping("/companies/{companyId}")
    public List<Employee> listByCompany(@PathVariable Long companyId) {
        return employeeService.listByCompany(companyId);
    }

    /** 调动：目标公司不存在时整体回滚，员工留在原公司。 */
    @PutMapping("/{employeeId}/company/{targetCompanyId}")
    public Employee transfer(@PathVariable Long employeeId, @PathVariable Long targetCompanyId) {
        return employeeService.transfer(employeeId, targetCompanyId);
    }
}