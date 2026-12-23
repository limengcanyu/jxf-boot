package org.asura.restful.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 更新用户请求：字段都可空，非空才更新。
 *
 * <p>三处补约束：{@code username} 原来只有 {@code @Size(max = 50)}，
 * 而创建时是 3~50——更新接口能把用户名改成 1 个字符，改完再创建同名用户就撞不一致的数据。
 * {@code status} 原来没有任何范围约束，可以写成 99。
 *
 * <p>2026-12 再补"不能改成空白"：{@code @Size(min = 3)} 对 {@code "   "}（三个空格）是合法的，
 * 实测 {@code PUT {"username":"   "}} 返回 200、用户名真的变成三个空格；{@code @Email} 对空串
 * 返回 true，{@code PUT {"email":""}} 也能把邮箱清成空串——之后第二个用户再清空会被
 * {@code existsByEmail} 判成"邮箱已被注册"。
 * 更新语义是"字段为 null 才表示不改"，所以不能用 {@code @NotBlank}（它会把 null 也判成违规），
 * 只能用对 null 放行的 {@code @Pattern} / {@code @Size(min = 1)}。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "更新用户请求")
public class UserUpdateRequest {

    @Size(min = 3, max = 50, message = "用户名长度必须在3-50之间")
    @Pattern(regexp = ".*\\S.*", message = "用户名不能全是空白字符")
    @Schema(description = "用户名", example = "zhangsan")
    private String username;

    @Email(message = "邮箱格式不正确")
    @Size(min = 1, message = "邮箱不能为空")
    @Schema(description = "邮箱", example = "zhangsan@example.com")
    private String email;

    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "手机号格式不正确")
    @Schema(description = "手机号", example = "13800138000")
    private String phone;

    @Size(min = 6, max = 100, message = "密码长度必须在6-100之间")
    @Schema(description = "密码", example = "newpassword123")
    private String password;

    @Size(max = 50, message = "昵称长度不能超过50")
    @Schema(description = "昵称", example = "张三")
    private String nickname;

    @Min(value = 0, message = "状态只能是 0 或 1")
    @Max(value = 1, message = "状态只能是 0 或 1")
    @Schema(description = "状态：0 禁用 / 1 正常", example = "1")
    private Integer status;
}
