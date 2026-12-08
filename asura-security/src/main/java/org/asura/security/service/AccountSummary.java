package org.asura.security.service;

import org.asura.security.persist.UserAccount;

/**
 * 列表用的账号摘要（不带角色，避免逐行查角色的 N+1）。
 */
public record AccountSummary(String username, String email, boolean enabled) {

    public static AccountSummary from(UserAccount account) {
        return new AccountSummary(account.getUsername(), account.getEmail(), account.isEnabled());
    }
}