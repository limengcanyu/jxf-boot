package org.asura.shardingsphere.domain;

/**
 * 客户（{@code t_customer}）。在加密规格里 {@code mobile} 是逻辑列，库里只有密文列 {@code mobile_cipher}。
 */
public record Customer(Long id, String name, String mobile) {

    public Customer {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("姓名不能为空");
        }
        if (mobile == null || !mobile.matches("\\d{11}")) {
            throw new IllegalArgumentException("手机号必须是 11 位数字");
        }
    }

    public static Customer create(String name, String mobile) {
        return new Customer(null, name, mobile);
    }

    public Customer withId(Long newId) {
        return new Customer(newId, name, mobile);
    }
}
