package org.asura.shardingsphere.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.asura.shardingsphere.infrastructure.persistence.entity.OrderEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 订单 Mapper。没有 XML：分片改写发生在 JDBC 层，MP 生成的 SQL 原样交给 ShardingSphere 就够。
 */
@Mapper
public interface OrderMapper extends BaseMapper<OrderEntity> {
}
