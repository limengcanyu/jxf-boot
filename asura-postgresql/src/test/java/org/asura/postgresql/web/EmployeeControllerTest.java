package org.asura.postgresql.web;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.asura.postgresql.domain.Employee;
import org.asura.postgresql.exception.SalaryBudgetExceededException;
import org.asura.postgresql.service.EmployeeService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 员工接口的协议层：入职 201、按公司列表、调动路径绑定、预算超限映射 409。
 */
@WebMvcTest(EmployeeController.class)
@ContextConfiguration(classes = {EmployeeController.class, ApiExceptionHandler.class})
class EmployeeControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private EmployeeService employeeService;

    private static Employee employee() {
        Employee e = new Employee();
        e.setId(3L);
        e.setCompanyId(5L);
        e.setName("张三");
        e.setSalary(new BigDecimal("10000.00"));
        e.setVersion(0);
        return e;
    }

    @Test
    @DisplayName("POST /employees/companies/{id} → 201")
    void hire() throws Exception {
        given(employeeService.hire(eq(5L), eq("张三"), eq(new BigDecimal("10000.00")))).willReturn(employee());

        mockMvc.perform(post("/employees/companies/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"张三","salary":10000.00}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.companyId").value(5));
    }

    @Test
    @DisplayName("POST 缺 name → 400")
    void hireValidation() throws Exception {
        mockMvc.perform(post("/employees/companies/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"salary":10000.00}
                                """))
                .andExpect(status().isBadRequest());

        then(employeeService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("GET /employees/companies/{id} → 列表")
    void list() throws Exception {
        given(employeeService.listByCompany(5L)).willReturn(List.of(employee()));

        mockMvc.perform(get("/employees/companies/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("张三"));
    }

    @Test
    @DisplayName("PUT /employees/{id}/company/{target} → 两个路径变量都要绑定对")
    void transfer() throws Exception {
        Employee moved = employee();
        moved.setCompanyId(6L);
        given(employeeService.transfer(3L, 6L)).willReturn(moved);

        mockMvc.perform(put("/employees/3/company/6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(6));
    }

    @Test
    @DisplayName("PUT 预算不足 → 409（异常信息里带预算与薪资，方便前端提示）")
    void transferBudgetExceeded() throws Exception {
        given(employeeService.transfer(3L, 6L))
                .willThrow(new SalaryBudgetExceededException(6L, new BigDecimal("100"), new BigDecimal("200")));

        mockMvc.perform(put("/employees/3/company/6"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("预算不足")));
    }
}