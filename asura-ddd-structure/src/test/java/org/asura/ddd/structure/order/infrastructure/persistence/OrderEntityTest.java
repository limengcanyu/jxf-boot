package org.asura.ddd.structure.order.infrastructure.persistence;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** 订单主表映射对象：每个字段的读写都要对得上列。 */
class OrderEntityTest {

    @Test
    void accessorsRoundTripEveryColumn() {
        OrderEntity entity = new OrderEntity();
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        entity.setId("o1");
        entity.setUserId("u1");
        entity.setShippingProvince("浙江省");
        entity.setShippingCity("杭州市");
        entity.setShippingDistrict("西湖区");
        entity.setShippingDetail("文三路 100 号");
        entity.setShippingZipCode("310000");
        entity.setTotalAmount(new BigDecimal("798.00"));
        entity.setStatus("PENDING");
        entity.setVersion(2L);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);

        assertThat(entity.getId()).isEqualTo("o1");
        assertThat(entity.getUserId()).isEqualTo("u1");
        assertThat(entity.getShippingProvince()).isEqualTo("浙江省");
        assertThat(entity.getShippingCity()).isEqualTo("杭州市");
        assertThat(entity.getShippingDistrict()).isEqualTo("西湖区");
        assertThat(entity.getShippingDetail()).isEqualTo("文三路 100 号");
        assertThat(entity.getShippingZipCode()).isEqualTo("310000");
        assertThat(entity.getTotalAmount()).isEqualByComparingTo("798.00");
        assertThat(entity.getStatus()).isEqualTo("PENDING");
        assertThat(entity.getVersion()).isEqualTo(2L);
        assertThat(entity.getCreatedAt()).isEqualTo(now);
        assertThat(entity.getUpdatedAt()).isEqualTo(now);
    }
}