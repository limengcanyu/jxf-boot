package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.support.exception.BadRequestException;
import org.asura.mybatis.plus.support.exception.ConflictException;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 用户聚合。
 * <p>
 * 这里没有 MyBatis-Plus 的注解，也没有 Spring：表结构在 {@code UserEntity} 里，
 * 两者之间由 {@code UserConverter} 翻译。目的是让"年龄必须 1~150、用户名 3~32 位"这类规则
 * 能被纯单元测试直接覆盖，而不是只能在起完容器后测。
 */
public class User {

    private static final Pattern USERNAME = Pattern.compile("[a-zA-Z0-9_]{3,32}");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");

    private final Long id;
    private final String username;
    private int age;
    private String email;
    private UserStatus status;
    private Long version;
    private final LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private User(Long id, String username, int age, String email, UserStatus status,
                 Long version, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.username = username;
        this.age = age;
        this.email = email;
        this.status = status;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** 新建用户：id 交给 MyBatis-Plus 的雪花算法，版本从 0 开始。 */
    public static User register(String username, int age, String email) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new BadRequestException("用户名需为 3~32 位字母、数字或下划线：" + username);
        }
        requireAge(age);
        requireEmail(email);
        LocalDateTime now = LocalDateTime.now();
        return new User(null, username, age, email, UserStatus.ACTIVE, null, now, now);
    }

    public static User reconstruct(Long id, String username, int age, String email, UserStatus status,
                                   Long version, LocalDateTime createdAt, LocalDateTime updatedAt) {
        return new User(id, username, age, email, status, version, createdAt, updatedAt);
    }

    public void changeProfile(int age, String email) {
        requireAge(age);
        requireEmail(email);
        this.age = age;
        this.email = email;
        this.updatedAt = LocalDateTime.now();
    }

    public void disable() {
        if (status == UserStatus.DISABLED) {
            throw new ConflictException("用户已处于禁用状态：" + username);
        }
        this.status = UserStatus.DISABLED;
        this.updatedAt = LocalDateTime.now();
    }

    public void enable() {
        if (status == UserStatus.ACTIVE) {
            throw new ConflictException("用户已处于正常状态：" + username);
        }
        this.status = UserStatus.ACTIVE;
        this.updatedAt = LocalDateTime.now();
    }

    public void requireActive() {
        if (status != UserStatus.ACTIVE) {
            throw new ConflictException("用户当前为 %s（%s），无法执行该操作：%s"
                    .formatted(status.name(), status.description(), username));
        }
    }

    private static void requireAge(int age) {
        if (age < 1 || age > 150) {
            throw new BadRequestException("年龄应在 1~150 之间：" + age);
        }
    }

    private static void requireEmail(String email) {
        if (email == null || !EMAIL.matcher(email).matches()) {
            throw new BadRequestException("邮箱格式不正确：" + email);
        }
    }

    public Long id() {
        return id;
    }

    public String username() {
        return username;
    }

    public int age() {
        return age;
    }

    public String email() {
        return email;
    }

    public UserStatus status() {
        return status;
    }

    public Long version() {
        return version;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime updatedAt() {
        return updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof User other && Objects.equals(id, other.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
