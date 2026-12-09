package org.asura.shardingsphere.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.asura.shardingsphere.infrastructure.persistence.entity.AddressEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 地址 Mapper（广播表）。
 */
@Mapper
public interface AddressMapper extends BaseMapper<AddressEntity> {
}
