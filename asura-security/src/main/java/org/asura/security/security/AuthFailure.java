package org.asura.security.security;

/**
 * 令牌校验失败的原因。
 * <p>
 * 前端要区分这两件事：过期 → 去换新令牌；无效 → 清掉本地凭证重新登录。
 * 都回一句"未认证"等于让客户端自己猜。
 */
public enum AuthFailure {

    EXPIRED("凭据已过期", "访问令牌已过期，请刷新或重新登录"),
    INVALID("凭据无效", "访问令牌格式错误、签名不匹配或签发方不符，请重新登录");

    private final String title;
    private final String detail;

    AuthFailure(String title, String detail) {
        this.title = title;
        this.detail = detail;
    }

    public String title() {
        return title;
    }

    public String detail() {
        return detail;
    }
}