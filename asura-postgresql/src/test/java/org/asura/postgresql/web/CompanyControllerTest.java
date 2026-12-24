package org.asura.postgresql.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import org.asura.postgresql.domain.Address;
import org.asura.postgresql.domain.Company;
import org.asura.postgresql.domain.IndustryStat;
import org.asura.postgresql.exception.CompanyHasEmployeesException;
import org.asura.postgresql.exception.CompanyNotFoundException;
import org.asura.postgresql.exception.OptimisticLockConflictException;
import org.asura.postgresql.service.CompanyService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 公司接口的<b>协议层</b>：状态码、JSON 形状、参数绑定、校验失败与异常映射。
 *
 * <p>用 {@code @WebMvcTest} 而不是 standalone：真实容器里装了 {@code ApiExceptionHandler}，
 * 才能验证 404/409 的 problem+json 是这套 handler 真正给出的，而不是测试里手工挂的。
 */
@WebMvcTest(CompanyController.class)
@ContextConfiguration(classes = {CompanyController.class, ApiExceptionHandler.class})
class CompanyControllerTest {

    private static final String PROBLEM_JSON = "application/problem+json";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CompanyService companyService;

    private static Company company() {
        Company company = new Company();
        company.setId(1L);
        company.setName("阿斯");
        company.setIndustry("软件");
        company.setSalaryBudget(new BigDecimal("100000.00"));
        company.setAddress(new Address("浙江", "杭州", "文三路"));
        company.setVersion(0);
        return company;
    }

    @Test
    @DisplayName("POST /companies → 201，请求体字段原样交给 service（含 jsonb 地址）")
    void create() throws Exception {
        given(companyService.create(eq("阿斯"), eq("软件"), eq(new BigDecimal("100000.00")),
                eq(new Address("浙江", "杭州", "文三路")))).willReturn(company());

        mockMvc.perform(post("/companies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"阿斯","industry":"软件","salaryBudget":100000.00,
                                 "address":{"province":"浙江","city":"杭州","street":"文三路"}}
                                """))
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.address.city").value("杭州"));
    }

    @Test
    @DisplayName("POST /companies 校验失败 → 400，且是 problem+json 而不是 500")
    void createValidationFails() throws Exception {
        mockMvc.perform(post("/companies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","industry":"软件","salaryBudget":-1}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("name")))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("salaryBudget")));

        then(companyService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("POST /companies 小数位超限（1.234）→ 400，@Digits 生效")
    void createRejectsTooManyScale() throws Exception {
        mockMvc.perform(post("/companies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"阿斯","industry":"软件","salaryBudget":1.234}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /companies/{id} → 200")
    void getOne() throws Exception {
        given(companyService.require(1L)).willReturn(company());

        mockMvc.perform(get("/companies/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("阿斯"));
    }

    @Test
    @DisplayName("GET /companies/{id} 不存在 → 404 + problem+json")
    void getMissing() throws Exception {
        given(companyService.require(9L)).willThrow(new CompanyNotFoundException(9L));

        mockMvc.perform(get("/companies/9"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("资源不存在"));
    }

    @Test
    @DisplayName("GET /companies 不传参数 → page=1/size=10（默认值来自注解，不是 service）")
    void pageDefaults() throws Exception {
        given(companyService.page(isNull(), isNull(), eq(1L), eq(10L)))
                .willReturn(PageResult.of(List.of(company()), 1, 1, 10));

        mockMvc.perform(get("/companies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.records[0].name").value("阿斯"));
    }

    @Test
    @DisplayName("GET /companies?page=abc → 类型不匹配，必须是 400（当前实现会漏成 500）")
    void pageTypeMismatch() throws Exception {
        mockMvc.perform(get("/companies").param("page", "abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("PUT /companies/{id} → 200，null 字段表示不改")
    void update() throws Exception {
        given(companyService.update(eq(1L), eq("新名字"), isNull(), isNull(), isNull())).willReturn(company());

        mockMvc.perform(put("/companies/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"新名字"}
                                """))
                .andExpect(status().isOk())
                // 响应体必须回显 service 返回的对象：写成 return null 时 200 + 空 body 也算过
                .andExpect(jsonPath("$.name").value("阿斯"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    @DisplayName("PUT 传空串或纯空白 → 400：必填字段不能被「更新」成空白")
    void updateRejectsBlankFields() throws Exception {
        mockMvc.perform(put("/companies/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":""}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("参数校验失败"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("name")));

        mockMvc.perform(put("/companies/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"industry":"   "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("industry")));

        then(companyService).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("PUT 乐观锁冲突 → 409")
    void updateConflict() throws Exception {
        given(companyService.update(anyLong(), any(), any(), any(), any()))
                .willThrow(new OptimisticLockConflictException(1L, 2));

        mockMvc.perform(put("/companies/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"新名字"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("操作冲突"));
    }

    @Test
    @DisplayName("DELETE /companies/{id} → 204，无响应体")
    void deleteOne() throws Exception {
        mockMvc.perform(delete("/companies/1"))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));

        then(companyService).should().delete(1L);
    }

    @Test
    @DisplayName("DELETE 还有员工 → 409")
    void deleteConflict() throws Exception {
        org.mockito.BDDMockito.willThrow(new CompanyHasEmployeesException(1L, 2L))
                .given(companyService).delete(1L);

        mockMvc.perform(delete("/companies/1"))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("GET /companies/stats 与 /city/{city}/count 都能路由（顺序不能撞 /{id}）")
    void statsAndCityCount() throws Exception {
        given(companyService.statsByIndustry())
                .willReturn(List.of(new IndustryStat("软件", 2L, new BigDecimal("5000.00"), new BigDecimal("10000.00"))));
        given(companyService.countByCity("杭州")).willReturn(3L);

        mockMvc.perform(get("/companies/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].industry").value("软件"));

        mockMvc.perform(get("/companies/city/杭州/count"))
                .andExpect(status().isOk())
                .andExpect(content().string("3"));
    }

    @Test
    @DisplayName("POST /companies/batch → 返回实际新增条数")
    void importBatch() throws Exception {
        given(companyService.importBatch(any())).willReturn(2);

        mockMvc.perform(post("/companies/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Tenant-Id", "tenant_a")
                        .content("""
                                [{"name":"A","industry":"软件","salaryBudget":1.00,
                                  "address":{"province":"浙江","city":"杭州","street":"文三路 1 号"}},
                                 {"name":"B","industry":"软件","salaryBudget":2.00}]
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(2));

        // 四个 setter 逐个断言：只断言 inserted 条数时，删掉任一个都绿（service 是 mock，不校验内容）
        org.mockito.ArgumentCaptor<List<Company>> captor = org.mockito.ArgumentCaptor.captor();
        then(companyService).should().importBatch(captor.capture());
        Company first = captor.getValue().get(0);
        assertThat(first.getName()).isEqualTo("A");
        assertThat(first.getIndustry()).isEqualTo("软件");
        assertThat(first.getSalaryBudget()).isEqualByComparingTo("1.00");
        assertThat(first.getAddress()).isEqualTo(new org.asura.postgresql.domain.Address("浙江", "杭州", "文三路 1 号"));
        assertThat(captor.getValue().get(1).getName()).isEqualTo("B");
    }

    @Test
    @DisplayName("POST /companies/batch 元素校验失败 → 400（@Valid 必须写在 List 的元素上才会级联）")
    void importBatchValidatesElements() throws Exception {
        mockMvc.perform(post("/companies/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [{"name":"","industry":"软件","salaryBudget":1.00}]
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        // 校验没通过就不该进到业务层：否则空名称会一路插进库（不是 null，不会撞非空约束，静默脏数据）
        then(companyService).should(org.mockito.Mockito.never()).importBatch(any());
    }

    @Test
    @DisplayName("POST /companies/batch 元素字段超长 → 400，而不是撞库宽变 500")
    void importBatchRejectsOverlongName() throws Exception {
        String longName = "名".repeat(101);

        mockMvc.perform(post("/companies/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[{\"name\":\"" + longName + "\",\"industry\":\"软件\",\"salaryBudget\":1.00}]"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("POST /companies/batch 空数组 → 交给 service 的 0 条，不报 500")
    void importEmptyBatch() throws Exception {
        given(companyService.importBatch(any())).willReturn(0);

        mockMvc.perform(post("/companies/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("[]"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inserted").value(0));
    }

    @Test
    @DisplayName("坏 JSON → 400（当前实现漏成 500）")
    void malformedJson() throws Exception {
        mockMvc.perform(post("/companies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":"))
                .andExpect(status().isBadRequest());
    }
}