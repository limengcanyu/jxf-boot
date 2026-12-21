package org.asura.caffeine.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户对象，既是接口的请求体也是缓存的 value——约束直接写在这里，写缓存和读缓存用同一套口径。
 *
 * <p>为什么要标约束：{@code @CachePut(key = "#user.userId")} 在 {@code userId == null} 时
 * SpEL 求值直接 NPE，接口回 500，看起来像服务端崩了；而"名字是空白""年龄是 -5"这类脏数据
 * 原来会被原样写进缓存，等下一次命中缓存时又被当成真数据返回。这两类问题都得在入口挡掉。
 *
 * <p>{@code phone} 是可选字段：空的表示没留电话，留了就必须是 11 位手机号
 * （{@code @Pattern} 对 null 放行，所以不用再叠一个 {@code @NotBlank}）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class UserDTO {

    @NotNull(message = "userId 不能为空")
    @Positive(message = "userId 必须是正整数")
    private Long userId;

    @NotBlank(message = "userName 不能为空")
    @Size(max = 32, message = "userName 长度不能超过 32")
    private String userName;

    @Min(value = 0, message = "age 不能小于 0")
    @Max(value = 150, message = "age 不能大于 150")
    private Integer age;

    @Pattern(regexp = "^1[3-9]\\d{9}$", message = "phone 必须是 11 位手机号")
    private String phone;
}