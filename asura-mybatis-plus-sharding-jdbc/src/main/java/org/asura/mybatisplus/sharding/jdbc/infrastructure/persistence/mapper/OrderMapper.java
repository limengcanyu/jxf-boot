package org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.asura.mybatisplus.sharding.jdbc.infrastructure.persistence.entity.OrderEntity;

/**
 * 只声明 BaseMapper，不写 XML：分片之后手写 SQL 最容易踩的是"以为只查一张表"，
 * 让 MP 生成标准 SQL、交给分片层改写，反而更好排查。
 */
public interface OrderMapper extends BaseMapper<OrderEntity> {
}
