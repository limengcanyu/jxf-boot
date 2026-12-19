package org.asura.shardingsphere.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.asura.shardingsphere.infrastructure.persistence.entity.CustomerEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 客户 Mapper（加密列）。
 */
@Mapper
public interface CustomerMapper extends BaseMapper<CustomerEntity> {
}
