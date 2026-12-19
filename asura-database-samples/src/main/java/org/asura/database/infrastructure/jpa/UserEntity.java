package org.asura.database.infrastructure.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * JPA 实体。领域对象是 {@code User} record，这一层只负责映射。
 *
 * <p>主键不用 {@code @GeneratedValue}：四套实现统一由应用侧生成，差异才只在访问方式上。
 */
@Entity
@Table(name = "sys_user")
public class UserEntity {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 30)
    private String name;

    @Column(name = "age", nullable = false)
    private Integer age;

    @Column(name = "email", nullable = false, length = 120)
    private String email;

    protected UserEntity() {
    }

    public UserEntity(Long id, String name, Integer age, String email) {
        this.id = id;
        this.name = name;
        this.age = age;
        this.email = email;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public Integer getAge() {
        return age;
    }

    public String getEmail() {
        return email;
    }
}
