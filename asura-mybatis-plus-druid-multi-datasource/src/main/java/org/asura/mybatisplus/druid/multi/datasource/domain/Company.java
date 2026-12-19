package org.asura.mybatisplus.druid.multi.datasource.domain;

/**
 * 公司，住在公司库。
 */
public record Company(Long id, String code, String name) {

    public Company {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code 不能为空");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name 不能为空");
        }
    }
}
