package org.asura.mybatis.plus.audit;

/**
 * 当前操作人。
 * <p>
 * 只放 id 与展示名；示例从请求头取，生产环境应来自认证结果。头可以被伪造，
 * 所以这里只作为"审计归属"，不能当权限判断依据。
 */
public record Operator(String id, String name) {
}
