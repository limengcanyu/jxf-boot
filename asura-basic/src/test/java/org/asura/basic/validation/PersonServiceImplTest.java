package org.asura.basic.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.validation.groups.Default;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * service 层校验的调用契约。
 *
 * <p>最关键的一条是<b>分组必须同时传 Default</b>：Bean Validation 指定分组后只校验该组，
 * 单传 {@code Create} 会让 {@code @NotNull(name/age)} 全部跳过 —— 空对象被告知"保存成功"。
 * 这条行为已经在 {@code BeanValidatorTest} 里钉过一次，这里钉的是"调用方真的这么传了"。</p>
 */
class PersonServiceImplTest {

    private final BeanValidator beanValidator = mock(BeanValidator.class);
    private final PersonServiceImpl service = new PersonServiceImpl(beanValidator);

    private static Person person() {
        Person person = new Person();
        person.setName("张三");
        person.setAge(30);
        return person;
    }

    @Test
    @DisplayName("通过：Default 与 Create 两组一起交给校验器，返回成功文案")
    void savePassesBothGroups() {
        Person person = person();
        when(beanValidator.validate(person, Default.class, Person.Create.class)).thenReturn("");

        assertThat(service.save(person)).isEqualTo("保存成功");
        verify(beanValidator).validate(person, Default.class, Person.Create.class);
    }

    @Test
    @DisplayName("失败：校验器的错误串原样返回，不加工、不截断")
    void saveReturnsErrors() {
        Person person = new Person();
        when(beanValidator.validate(person, Default.class, Person.Create.class))
                .thenReturn("名称不能为空；年龄不能为空");

        assertThat(service.save(person)).isEqualTo("名称不能为空；年龄不能为空");
    }
}