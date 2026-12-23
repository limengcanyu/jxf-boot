package org.asura.security.web.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.nio.charset.StandardCharsets;

/**
 * 注册请求。
 * <p>
 * 密码有两个上限，理由不同，别把其中一个当成另一个：
 * <ul>
 *   <li>{@code @Size(min = 8, max = 64)} 是<b>字符</b>上限，管的是"别让人提交一个 1MB 的密码"；</li>
 *   <li>{@link #isPasswordWithinBcryptByteLimit()} 是<b>字节</b>上限 72，管的是 BCrypt 的硬边界。</li>
 * </ul>
 * 早先只有字符上限 64，注释里写着"BCrypt 只用前 72 字节，超出部分被静默丢弃"——
 * 这句话在 Spring Security 7 已经不成立了：{@code BCryptPasswordEncoder.encode} 对超过 72 字节的密码
 * 直接抛 {@code IllegalArgumentException: password cannot be more than 72 bytes}。
 * 于是"64 个汉字"（192 字节）能通过 Bean Validation，却在 service 里炸成 500——
 * 一个完全合法的用户输入换来服务端内部错误。字节校验挡在入口，回 400 并说清原因。
 */
public record RegisterRequest(
        @NotBlank(message = "用户名不能为空")
        @Pattern(regexp = "^[a-zA-Z0-9_.-]{3,32}$", message = "用户名只能是 3~32 位字母、数字、下划线、点或短横线")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(min = 8, max = 64, message = "密码长度需在 8~64 个字符之间")
        String password,

        @Email(message = "邮箱格式不正确")
        @Size(max = 100, message = "邮箱最长 100 个字符")
        String email,

        @Size(max = 64, message = "姓名最长 64 个字符")
        String fullName) {

    /** BCrypt 的硬边界：72 字节，不是 72 字符。 */
    public static final int BCRYPT_MAX_BYTES = 72;

    /**
     * 密码按 UTF-8 编码后的字节数不得超过 BCrypt 的 72 字节。
     * <p>
     * 一个汉字 3 字节，所以 24 个汉字正好 72 字节（边界可通过），25 个就是 75 字节（必须拒）。
     */
    @AssertTrue(message = "密码按 UTF-8 计算不能超过 72 字节（一个汉字占 3 字节，约 24 个汉字）")
    public boolean isPasswordWithinBcryptByteLimit() {
        return password == null || password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES;
    }
}
