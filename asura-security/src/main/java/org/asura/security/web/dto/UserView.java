package org.asura.security.web.dto;

import org.asura.security.service.AccountSnapshot;

import java.util.List;

/**
 * 账号详情。没有 password 字段——这是"永不返回密码哈希"的第一道闸。
 */
public record UserView(String username, String email, String fullName, boolean enabled, List<String> roles) {

    public static UserView from(AccountSnapshot snapshot) {
        return new UserView(snapshot.username(), snapshot.email(), snapshot.fullName(),
                snapshot.enabled(), snapshot.roles());
    }
}