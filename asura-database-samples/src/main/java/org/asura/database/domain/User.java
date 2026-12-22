package org.asura.database.domain;

/**
 * 用户（{@code sys_user}）。四种访问方式共用同一个领域对象。
 */
public record User(Long id, String name, Integer age, String email) {

    public User {
        if (id == null || id <= 0) {
            throw new IllegalArgumentException("用户 ID 必须为正数");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("姓名不能为空");
        }
        if (name.length() > 30) {
            throw new IllegalArgumentException("姓名最长 30 个字符");
        }
        if (age == null || age < 0 || age > 150) {
            throw new IllegalArgumentException("年龄必须在 0 ~ 150 之间");
        }
        if (email == null || !email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("邮箱格式不正确");
        }
        if (email.length() > 120) {
            throw new IllegalArgumentException("邮箱最长 120 个字符");
        }
    }
}
