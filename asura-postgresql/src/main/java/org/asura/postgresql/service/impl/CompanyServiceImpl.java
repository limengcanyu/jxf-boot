package org.asura.postgresql.service.impl;

import org.asura.postgresql.dao.entity.Company;
import org.asura.postgresql.dao.mapper.CompanyMapper;
import org.asura.postgresql.service.ICompanyService;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * <p>
 *  服务实现类
 * </p>
 *
 * @author rock.jiang
 * @since 2020-05-23
 */
@Service
public class CompanyServiceImpl extends ServiceImpl<CompanyMapper, Company> implements ICompanyService {

}
