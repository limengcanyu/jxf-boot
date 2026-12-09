package org.asura.shardingsphere.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.asura.shardingsphere.infrastructure.persistence.entity.OrderItemEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 订单项 Mapper。
 */
@Mapper
public interface OrderItemMapper extends BaseMapper<OrderItemEntity> {
}
