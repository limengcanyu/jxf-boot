package org.asura.mybatis.plus.domain;

/** 用户状态。库里存名字而不是序号：加一行 diff 就能看懂，加枚举值也不用担心顺序错位。 */
public enum UserStatus {

    ACTIVE("正常"),
    DISABLED("已禁用");

    private final String description;

    UserStatus(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
