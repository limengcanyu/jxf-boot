package org.asura.mybatisplus.druid.multi.datasource.web.dto;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;

public record CompanyResponse(Long id, String code, String name) {

    public static CompanyResponse from(Company company) {
        return new CompanyResponse(company.id(), company.code(), company.name());
    }
}
