package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.converter.CompanyConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.entity.CompanyEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.mapper.CompanyMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompanyRepositoryImplTest {

    private final CompanyMapper mapper = mock(CompanyMapper.class);

    private final CompanyRepositoryImpl repository =
            new CompanyRepositoryImpl(mapper, new CompanyConverter());

    @Test
    @DisplayName("findById 命中/未命中")
    void findById() {
        when(mapper.selectById(1L)).thenReturn(entity(1L, "C001", "成都光影科技有限公司"));
        when(mapper.selectById(9L)).thenReturn(null);

        assertThat(repository.findById(1L)).map(Company::code).contains("C001");
        assertThat(repository.findById(9L)).isEmpty();
    }

    @Test
    @DisplayName("findAll 按 id 升序映射")
    void findAll() {
        when(mapper.selectList(any())).thenReturn(List.of(
                entity(1L, "C001", "成都光影科技有限公司"),
                entity(2L, "C002", "上海云栈信息技术有限公司")));

        assertThat(repository.findAll()).extracting(Company::code).containsExactly("C001", "C002");
    }

    private static CompanyEntity entity(Long id, String code, String name) {
        CompanyEntity entity = new CompanyEntity();
        entity.setId(id);
        entity.setCode(code);
        entity.setName(name);
        return entity;
    }

}