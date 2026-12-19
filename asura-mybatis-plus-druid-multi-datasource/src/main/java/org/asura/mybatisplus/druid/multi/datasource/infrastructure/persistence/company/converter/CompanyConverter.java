package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.converter;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.entity.CompanyEntity;
import org.springframework.stereotype.Component;

@Component
public class CompanyConverter {

    public Company toDomain(CompanyEntity entity) {
        return new Company(entity.getId(), entity.getCode(), entity.getName());
    }
}
