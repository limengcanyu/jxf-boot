package org.asura.postgresql;

import com.alibaba.fastjson2.JSONObject;
import org.asura.postgresql.dao.entity.Company;
import org.asura.postgresql.service.ICompanyService;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@Slf4j
@SpringBootTest
public class ICompanyServiceTest {
    @Autowired
    private ICompanyService companyService;

    @Test
    public void test() {
        Company company = companyService.getById(1);
        log.debug("company: {}", JSONObject.toJSONString(company));
    }
}
