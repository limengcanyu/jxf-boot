package org.asura.ddd.structure.user.domain.model;

import org.asura.ddd.structure.shared.exception.BadRequestException;
import org.asura.ddd.structure.shared.exception.ConflictException;

import java.time.Instant;

import org.asura.ddd.structure.shared.time.DomainTime;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 用户聚合根。
 * <p>
 * 不依赖 Spring、不依赖持久化：只有字段、工厂方法和表达业务规则的方法，
 * 因此可以被纯单元测试直接 new 出来验证，不需要起上下文。
 * <p>
 * 状态变更一律走方法、不提供 setter——否则"用户名不可改"这类规则就没地方守。
 */
public class User {

    private static final Pattern USERNAME = Pattern.compile("[a-zA-Z0-9_]{3,32}");
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.]+");

    private final String id;
    private final String username;
    private final Instant createdAt;
    private String email;
    private PhoneNumber phoneNumber;
    private Address address;
    private boolean enabled;
    private Instant updatedAt;

    private User(String id, String username, String email, PhoneNumber phoneNumber, Address address,
                 boolean enabled, Instant createdAt, Instant updatedAt) {
        this.id = id;
        this.username = username;
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.address = address;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /** 注册新用户：校验格式，生成 id，初始为启用状态。 */
    public static User register(String username, String email, PhoneNumber phoneNumber, Address address) {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new BadRequestException("用户名需为 3~32 位字母、数字或下划线：" + username);
        }
        requireEmail(email);
        if (phoneNumber == null || address == null) {
            throw new BadRequestException("手机号与地址不能为空");
        }
        Instant now = DomainTime.now();
        return new User(UUID.randomUUID().toString(), username, email, phoneNumber, address, true, now, now);
    }

    /** 从持久化数据重建，只给仓储用：不做业务校验，避免历史脏数据把读操作打挂。 */
    public static User reconstruct(String id, String username, String email, PhoneNumber phoneNumber,
                                   Address address, boolean enabled, Instant createdAt, Instant updatedAt) {
        return new User(id, username, email, phoneNumber, address, enabled, createdAt, updatedAt);
    }

    public void updateProfile(String email, PhoneNumber phoneNumber, Address address) {
        requireEmail(email);
        if (phoneNumber == null || address == null) {
            throw new BadRequestException("手机号与地址不能为空");
        }
        this.email = email;
        this.phoneNumber = phoneNumber;
        this.address = address;
        this.updatedAt = DomainTime.now();
    }

    public void disable() {
        this.enabled = false;
        this.updatedAt = DomainTime.now();
    }

    public void enable() {
        this.enabled = true;
        this.updatedAt = DomainTime.now();
    }

    /**
     * 下单等场景要求账号可用：被禁用的账号仍可查询，但不能继续产生新业务。
     *
     * <p>这里必须是 409（状态冲突）而不是 404：账号是真的存在，只是此刻不允许下单。
     * 曾经抛的是 {@code UserNotFoundException}，于是"被禁用的用户下单"在客户端看起来像
     * "用户不存在"，前端会把用户踢去重新注册——一个错误的、无法自救的引导。
     */
    public void requireEnabled() {
        if (!enabled) {
            throw new ConflictException("账号已禁用，不能继续下单：" + id);
        }
    }

    private static void requireEmail(String email) {
        if (email == null || !EMAIL.matcher(email).matches()) {
            throw new BadRequestException("邮箱格式不正确：" + email);
        }
    }

    public String id() {
        return id;
    }

    public String username() {
        return username;
    }

    public String email() {
        return email;
    }

    public PhoneNumber phoneNumber() {
        return phoneNumber;
    }

    public Address address() {
        return address;
    }

    public boolean enabled() {
        return enabled;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
