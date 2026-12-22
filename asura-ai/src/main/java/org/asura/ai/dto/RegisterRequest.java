package org.asura.ai.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.asura.ai.entity.User;

/**
 * 注册请求体。
 *
 * <p>注册接口原来直接收 {@code @RequestBody User}——实体就是入参，后果有三层：
 * <ul>
 *   <li><b>能指定主键</b>：{@code {"id":"attacker-chosen-id",...}} 会原样成为 {@code users.id}
 *       （{@code IdType.ASSIGN_UUID} 只在 id 为空时才生成），攻击者可以先占一个 id，
 *       再让真实注册撞上它；</li>
 *   <li><b>能传任意列</b>：{@code role}、{@code createdAt}、{@code updatedAt} 全都能从请求体绑进来
 *       （{@code role} 在服务层被强制改回 {@code USER}，属于"事后堵"，不是"入口就不给"）；</li>
 *   <li><b>校验落在服务里</b>：{@code isEmpty()} 判的是"空串"，{@code "   "} 能过，
 *       于是三个空格的用户名也能注册成功。</li>
 * </ul>
 *
 * <p>这个 record 是入口白名单：只有三个字段，其余一律进不来。校验分两层——Bean Validation 挡住
 * 明显的格式问题（400 + {@code details} 点名哪个字段），服务层再兜一层（内部调用不走 DTO）。
 *
 * <p>用户名与邮箱在紧凑构造器里 trim：{@code users.username}/{@code users.email} 都是 UNIQUE，
 * 而 {@code " alice "} 与 {@code "alice"} 在 MySQL 眼里是两个值。trim 之后
 * {@code @NotBlank}（判 trim 后是否为空）与 {@code @Size} 才是在真实落库值上生效。
 * 密码不 trim：前后空格可能是密码的一部分，改了就是另一串密码。
 */
public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 100, message = "用户名长度需在 3-100 之间")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 72, message = "密码长度需在 8-72 之间（BCrypt 只取前 72 字节）")
        String password,

        @NotBlank(message = "邮箱不能为空")
        @Email(message = "邮箱格式不正确")
        @Size(max = 255, message = "邮箱长度不能超过 255")
        String email) {

    public RegisterRequest {
        username = username == null ? null : username.trim();
        email = email == null ? null : email.trim();
    }

    /** 转成实体交给服务层：只带这三个字段，id / role / 时间戳由服务层决定。 */
    public User toUser() {
        User user = new User();
        user.setUsername(username);
        user.setEmail(email);
        user.setPassword(password);
        return user;
    }
}
