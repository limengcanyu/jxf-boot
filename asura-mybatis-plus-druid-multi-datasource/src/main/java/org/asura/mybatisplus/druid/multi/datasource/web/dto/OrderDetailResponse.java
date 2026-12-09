package org.asura.mybatisplus.druid.multi.datasource.web.dto;

/**
 * 跨库读的结果：订单来自订单库，用户来自用户库，公司来自公司库。
 *
 * <p>跨库<b>读</b>是安全的（没有一致性写入问题），只有跨库<b>写</b>才需要事务/补偿。
 */
public record OrderDetailResponse(OrderResponse order, UserResponse user, CompanyResponse company) {
}
