package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.CompanyRepository;
import org.asura.mybatisplus.druid.multi.datasource.exception.ResourceNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompanyServiceTest {

    private final CompanyRepository repository = mock(CompanyRepository.class);

    private final CompanyService service = new CompanyService(repository);

    @Test
    @DisplayName("findAll 原样返回")
    void findAllDelegates() {
        List<Company> companies = List.of(new Company(1L, "C001", "成都光影科技有限公司"));
        when(repository.findAll()).thenReturn(companies);

        assertThat(service.findAll()).isSameAs(companies);
    }

    @Test
    @DisplayName("require 存在返回、缺失 404")
    void requireOrThrow() {
        Company company = new Company(1L, "C001", "成都光影科技有限公司");
        when(repository.findById(1L)).thenReturn(Optional.of(company));
        when(repository.findById(2L)).thenReturn(Optional.empty());

        assertThat(service.require(1L)).isSameAs(company);
        assertThatThrownBy(() -> service.require(2L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("公司 不存在：2");
    }

}