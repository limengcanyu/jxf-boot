package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.converter;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.entity.CompanyEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CompanyConverterTest {

    private final CompanyConverter converter = new CompanyConverter();

    @Test
    @DisplayName("实体与领域对象字段一一对应")
    void toDomain() {
        CompanyEntity entity = new CompanyEntity();
        entity.setId(1L);
        entity.setCode("C001");
        entity.setName("成都光影科技有限公司");

        Company company = converter.toDomain(entity);

        assertThat(company).isEqualTo(new Company(1L, "C001", "成都光影科技有限公司"));
        assertThat(entity.getId()).isEqualTo(1L);
        assertThat(entity.getCode()).isEqualTo("C001");
        assertThat(entity.getName()).isEqualTo("成都光影科技有限公司");
    }

}