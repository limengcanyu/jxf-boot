package org.asura.database.infrastructure.jpa;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import org.springframework.data.domain.Persistable;

/**
 * JPA 实体。领域对象是 {@code User} record，这一层只负责映射。
 *
 * <p>主键不用 {@code @GeneratedValue}：四套实现统一由应用侧生成，差异才只在访问方式上。
 *
 * <p>实现 {@link Persistable} 是为了把"插入"和"更新"分开：{@code JpaRepository.save()} 只看主键是否为空，
 * 主键由应用侧生成（永远非空）→ 一律走 {@code merge}，于是"插入一条主键已存在的记录"变成静默 UPDATE，
 * 把别人的行覆盖掉还返回成功。另外三套实现这时都会抛唯一键冲突，四套行为不一致，且 JPA 这边是丢数据的那一侧。
 * 现在 {@link #isNew()} 由调用方显式指定：{@code insert} 置 true 走 {@code persist}（真 INSERT，冲突由数据库拦），
 * {@code update} 置 false 走 {@code merge}（按主键更新）。
 */
@Entity
@Table(name = "sys_user")
public class UserEntity implements Persistable<Long> {

    @Id
    @Column(name = "id")
    private Long id;

    @Column(name = "name", nullable = false, length = 30)
    private String name;

    @Column(name = "age", nullable = false)
    private Integer age;

    @Column(name = "email", nullable = false, length = 120)
    private String email;

    /** 不落库：只用来告诉 Spring Data 该走 persist 还是 merge。 */
    @Transient
    private boolean isNew;

    protected UserEntity() {
    }

    public UserEntity(Long id, String name, Integer age, String email, boolean isNew) {
        this.id = id;
        this.name = name;
        this.age = age;
        this.email = email;
        this.isNew = isNew;
    }

    @Override
    public Long getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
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
