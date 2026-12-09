package org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company;

import java.util.List;
import java.util.Optional;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.CompanyRepository;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.converter.CompanyConverter;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.entity.CompanyEntity;
import org.asura.mybatisplus.druid.multi.datasource.infrastructure.persistence.company.mapper.CompanyMapper;
import org.springframework.stereotype.Repository;

@Repository
public class CompanyRepositoryImpl implements CompanyRepository {

    private final CompanyMapper mapper;

    private final CompanyConverter converter;

    public CompanyRepositoryImpl(CompanyMapper mapper, CompanyConverter converter) {
        this.mapper = mapper;
        this.converter = converter;
    }

    @Override
    public Optional<Company> findById(Long id) {
        return Optional.ofNullable(mapper.selectById(id)).map(converter::toDomain);
    }

    @Override
    public List<Company> findAll() {
        return mapper.selectList(Wrappers.<CompanyEntity>lambdaQuery()
                        .orderByAsc(CompanyEntity::getId))
                .stream()
                .map(converter::toDomain)
                .toList();
    }
}
