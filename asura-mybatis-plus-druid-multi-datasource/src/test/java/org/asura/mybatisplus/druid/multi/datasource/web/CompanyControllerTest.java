package org.asura.mybatisplus.druid.multi.datasource.web;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.service.CompanyService;
import org.asura.mybatisplus.druid.multi.datasource.web.dto.CompanyResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompanyControllerTest {

    private final CompanyService companyService = mock(CompanyService.class);

    private final CompanyController controller = new CompanyController(companyService);

    @Test
    @DisplayName("列表映射公司库数据")
    void listMapsCompanies() {
        when(companyService.findAll()).thenReturn(List.of(
                new Company(1L, "C001", "成都光影科技有限公司"),
                new Company(2L, "C002", "上海云栈信息技术有限公司")));

        List<CompanyResponse> body = controller.list();

        assertThat(body).extracting(CompanyResponse::code).containsExactly("C001", "C002");
        assertThat(body.get(1).name()).isEqualTo("上海云栈信息技术有限公司");
    }

}