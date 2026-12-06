package org.asura.mybatisplus.druid.multi.datasource.service;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import org.asura.mybatisplus.druid.multi.datasource.artanis.dao.entity.SysUser;
import org.asura.mybatisplus.druid.multi.datasource.artanis.service.SysUserService;
import org.asura.mybatisplus.druid.multi.datasource.samuro.dao.entity.SysCompany;
import org.asura.mybatisplus.druid.multi.datasource.samuro.service.SysCompanyService;
import org.asura.mybatisplus.druid.multi.datasource.valeera.dao.entity.SysOrder;
import org.asura.mybatisplus.druid.multi.datasource.valeera.service.SysOrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

/**
 * <p>Description: </p>
 *
 * @author Rock Jiang
 * @version 1.0
 * @date 2018/5/23 0023
 */
@SpringBootTest
public class ServiceTest {
    @Autowired
    SysUserService sysUserService;
    @Autowired
    SysCompanyService sysCompanyService;
    @Autowired
    SysOrderService sysOrderService;

    @Test
    public void select() {
        //阿塔尼斯数据库表
        QueryWrapper<SysUser> entityWrapper = new QueryWrapper<>();
        List<SysUser> sysUserList = sysUserService.list(entityWrapper);
        System.out.println("sysUserList: " + JSON.toJSONString(sysUserList));

        //萨穆罗数据库表
        QueryWrapper<SysCompany> companyEntityWrapper = new QueryWrapper<>();
        List<SysCompany> companyList = sysCompanyService.list(companyEntityWrapper);
        System.out.println("companyList: " + JSON.toJSONString(companyList));

        //瓦莉拉数据库表
        QueryWrapper<SysOrder> orderEntityWrapper = new QueryWrapper<>();
        List<SysOrder> orderList = sysOrderService.list(orderEntityWrapper);
        System.out.println("orderList: " + JSON.toJSONString(orderList));

    }
}
