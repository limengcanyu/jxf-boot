package org.asura.postgresql.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.asura.postgresql.domain.Employee;

/**
 * 员工 Mapper：只用到 BaseMapper 的能力。
 */
public interface EmployeeMapper extends BaseMapper<Employee> {
}