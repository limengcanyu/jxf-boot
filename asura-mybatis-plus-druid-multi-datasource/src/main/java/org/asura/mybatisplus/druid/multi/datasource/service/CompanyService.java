package org.asura.mybatisplus.druid.multi.datasource.service;

import java.util.List;

import org.asura.mybatisplus.druid.multi.datasource.datasource.Database;
import org.asura.mybatisplus.druid.multi.datasource.datasource.UseDataSource;
import org.asura.mybatisplus.druid.multi.datasource.domain.Company;
import org.asura.mybatisplus.druid.multi.datasource.domain.repository.CompanyRepository;
import org.asura.mybatisplus.druid.multi.datasource.support.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

@Service
public class CompanyService {

    private final CompanyRepository companyRepository;

    public CompanyService(CompanyRepository companyRepository) {
        this.companyRepository = companyRepository;
    }

    @UseDataSource(Database.COMPANY)
    public List<Company> findAll() {
        return companyRepository.findAll();
    }

    @UseDataSource(Database.COMPANY)
    public Company require(Long id) {
        return companyRepository.findById(id)
                .orElseThrow(() -> ResourceNotFoundException.of("公司", id));
    }
}
