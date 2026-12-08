package org.asura.modulith.structure.user.dto;

import org.asura.modulith.structure.user.UserAccount;

/**
 * 用户视图。
 */
public record UserView(long id, String username, String displayName) {

    public static UserView from(UserAccount account) {
        return new UserView(account.id(), account.username(), account.displayName());
    }
}
