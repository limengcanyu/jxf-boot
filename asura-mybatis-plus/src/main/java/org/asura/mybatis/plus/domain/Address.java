package org.asura.mybatis.plus.domain;

import org.asura.mybatis.plus.support.exception.BadRequestException;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

/** 收货地址：属于用户，按 userId 关联。 */
public class Address {

    private static final Pattern PHONE = Pattern.compile("\\d{7,15}");

    private Long id;
    private final Long userId;
    private String receiver;
    private String phone;
    private String detail;
    private final LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    private Address(Long id, Long userId, String receiver, String phone, String detail,
                    LocalDateTime createdAt, LocalDateTime updatedAt) {
        this.id = id;
        this.userId = userId;
        this.receiver = receiver;
        this.phone = phone;
        this.detail = detail;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Address create(Long userId, String receiver, String phone, String detail) {
        if (userId == null) {
            throw new BadRequestException("地址必须属于一个用户");
        }
        if (receiver == null || receiver.isBlank()) {
            throw new BadRequestException("收货人不能为空");
        }
        if (phone == null || !PHONE.matcher(phone).matches()) {
            throw new BadRequestException("手机号应为 7~15 位数字：" + phone);
        }
        if (detail == null || detail.isBlank()) {
            throw new BadRequestException("详细地址不能为空");
        }
        LocalDateTime now = LocalDateTime.now();
        return new Address(null, userId, receiver, phone, detail, now, now);
    }

    public static Address reconstruct(Long id, Long userId, String receiver, String phone, String detail,
                                      LocalDateTime createdAt, LocalDateTime updatedAt) {
        return new Address(id, userId, receiver, phone, detail, createdAt, updatedAt);
    }

    public Long id() {
        return id;
    }

    public Long userId() {
        return userId;
    }

    public String receiver() {
        return receiver;
    }

    public String phone() {
        return phone;
    }

    public String detail() {
        return detail;
    }

    public LocalDateTime createdAt() {
        return createdAt;
    }

    public LocalDateTime updatedAt() {
        return updatedAt;
    }
}
