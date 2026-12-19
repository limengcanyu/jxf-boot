package org.asura.postgresql.domain;

/**
 * 公司地址，落库为 PostgreSQL 的 {@code jsonb} 列。
 *
 * <p>用 record 是因为它天然不可变、序列化稳定；映射靠 {@code AddressTypeHandler}。</p>
 */
public record Address(String province, String city, String street) {
}