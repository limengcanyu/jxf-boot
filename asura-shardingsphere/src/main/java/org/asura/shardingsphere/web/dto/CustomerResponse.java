package org.asura.shardingsphere.web.dto;

import org.asura.shardingsphere.domain.Customer;

/**
 * 客户响应体。加密规格下这里返回的仍应是明文。
 */
public record CustomerResponse(Long id, String name, String mobile) {

    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.id(), customer.name(), customer.mobile());
    }
}
