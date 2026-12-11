package org.asura.basic.validation;

import jakarta.validation.groups.Default;
import org.springframework.stereotype.Service;

/**
 * 整改前 {@code save(@Valid Person person)} 上标了 {@code @Valid}——在接口方法参数上它是装饰：
 * 方法参数校验要类上有 {@code @Validated} 且由 Spring 代理调用才生效，这里既没有也不可靠。
 * 真正起作用的是方法体里手工调的那次 {@code validatorService.validate(person)}。
 * 去掉 {@code @Valid}，避免"以为框架在校验"。
 *
 * <p>注意分组语义：{@code validate(person, Create.class)} 只校验 Create 组，
 * Default 组上的 {@code @NotNull} 会被整体跳过。要"默认约束 + 新增特有约束"一起生效，
 * 必须同时传 {@code Default.class}。这一点在第一次写测试时就踩到了——
 * 空对象居然被告知"保存成功"。
 */
@Service
public class PersonServiceImpl implements PersonService {

    private final BeanValidator beanValidator;

    public PersonServiceImpl(BeanValidator beanValidator) {
        this.beanValidator = beanValidator;
    }

    @Override
    public String save(Person person) {
        // Default 组必须一起传：Bean Validation 里指定分组后只校验该组，
        // 单传 Create 会让 @NotNull(name/age) 这些 Default 组约束全被跳过
        String errors = beanValidator.validate(person, Default.class, Person.Create.class);
        if (!errors.isEmpty()) {
            return errors;
        }
        return "保存成功";
    }
}
