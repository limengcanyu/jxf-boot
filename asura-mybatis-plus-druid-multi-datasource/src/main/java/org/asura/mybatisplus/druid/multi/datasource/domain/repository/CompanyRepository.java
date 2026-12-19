package org.asura.mybatisplus.druid.multi.datasource.domain.repository;

import java.util.List;
import java.util.Optional;

import org.asura.mybatisplus.druid.multi.datasource.domain.Company;

public interface CompanyRepository {

    Optional<Company> findById(Long id);

    List<Company> findAll();
}
