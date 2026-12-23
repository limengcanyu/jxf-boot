package org.asura.basic.validation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Null;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 被校验的对象。
 *
 * <p>三处改动：{@code @Max/@Min} 补中文 message（原来只有 @NotNull 有，年龄越界时返回英文
 * {@code must be less than or equal to 200}）；{@code id} 上加一个只属于 {@link Create} 组的
 * {@code @Null}——新增时不允许调用方自己指定 id，这个约束同时用来证明
 * {@code BeanValidator.validate(person, Create.class)} 里的 groups 真的被传下去了。
 */
@Data
public class Person {

    /** 新增场景必须为空，由服务端生成 */
    @Null(message = "新增时不能指定 id", groups = Create.class)
    private String id;

    @NotNull(message = "名称不能为空")
    @Size(max = 64, message = "名称不能超过 64 个字符")
    private String name;

    @NotNull(message = "年龄不能为空")
    @Max(value = 200, message = "年龄不能大于 200")
    @Min(value = 0, message = "年龄不能小于 0")
    private Integer age;

    /** 新增分组：只校验"新增时才成立"的约束 */
    public interface Create {
    }
}
