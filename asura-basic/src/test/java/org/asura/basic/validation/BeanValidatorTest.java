package org.asura.basic.validation;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("非 Controller 层校验：默认组与分组约束")
class BeanValidatorTest {

    private static BeanValidator beanValidator;

    @BeforeAll
    static void setUp() {
        // 直接建一个标准 Validator，不依赖 Spring 上下文
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        beanValidator = new BeanValidatorImpl(validator);
    }

    private Person person() {
        Person person = new Person();
        person.setName("张三");
        person.setAge(30);
        return person;
    }

    @Test
    @DisplayName("合法对象返回空串")
    void valid() {
        assertThat(beanValidator.validate(person())).isEmpty();
    }

    @Test
    @DisplayName("两个字段都为空时，两条错误用分号拼在一起")
    void bothMissing() {
        String errors = beanValidator.validate(new Person());
        assertThat(errors).contains("名称不能为空").contains("；").contains("年龄不能为空");
    }

    @Test
    @DisplayName("年龄越界返回中文提示，不是 Bean Validation 默认的英文")
    void ageOutOfRange() {
        Person person = person();
        person.setAge(300);
        assertThat(beanValidator.validate(person)).isEqualTo("年龄不能大于 200");
    }

    @Test
    @DisplayName("分组约束在 Default 组下不生效")
    void groupIgnoredByDefault() {
        Person person = person();
        person.setId("caller-supplied");
        assertThat(beanValidator.validate(person)).isEmpty();
    }

    @Test
    @DisplayName("传了 Create 组，分组约束才生效——证明 groups 真的传下去了")
    void groupApplied() {
        Person person = person();
        person.setId("caller-supplied");
        assertThat(beanValidator.validate(person, Person.Create.class))
                .isEqualTo("新增时不能指定 id");
    }

    @Test
    @DisplayName("只传 Create 组会跳过 Default 组：空对象的必填约束不生效")
    void createGroupAloneSkipsDefault() {
        assertThat(beanValidator.validate(new Person(), Person.Create.class)).isEmpty();
    }

    @Test
    @DisplayName("Default + Create 一起传，两组约束都生效")
    void defaultAndCreateTogether() {
        Person person = new Person();
        person.setId("caller-supplied");
        String errors = beanValidator.validate(person,
                jakarta.validation.groups.Default.class, Person.Create.class);
        assertThat(errors).contains("新增时不能指定 id").contains("名称不能为空").contains("年龄不能为空");
    }

    @Test
    @DisplayName("不许传 null 对象")
    void nullObject() {
        assertThat(beanValidator.validate(null)).isEqualTo("校验对象不能为空");
    }

    @Test
    @DisplayName("groups 传 null 等价于不传，走 Default 组")
    void nullGroupsFallsBackToDefault() {
        Person person = new Person();

        // groups == null 这个分支只有显式传 null 才走得到：可变参数不传时是零长数组，不是 null
        String errors = beanValidator.validate(person, (Class<?>[]) null);

        assertThat(errors).contains("名称不能为空").contains("年龄不能为空");
    }
}
