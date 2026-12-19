package org.asura.knife4j.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 人员请求体。
 *
 * <p>{@code workExperiences} 的默认值是 {@code new ArrayList<>()} 而不是 null，这是有意的：
 * 表单绑定和 JSON 里都没带这个字段时，控制器里的 {@code request.getWorkExperiences().isEmpty()}
 * 才能安全执行。默认值一旦被删成 null，接口会在空数组场景直接 NPE。
 */
class PersonRequestTest {

    @Test
    @DisplayName("新实例的工作经历是空列表而不是 null")
    void workExperiencesDefaultsToEmptyList() {
        PersonRequest request = new PersonRequest();

        assertThat(request.getWorkExperiences()).isNotNull().isEmpty();
    }

    @Test
    @DisplayName("setter 能改到三个字段")
    void settersMutateAllFields() {
        PersonRequest request = new PersonRequest();
        List<WorkExperience> experiences = new ArrayList<>();
        experiences.add(new WorkExperience("某某科技", "后端开发", "2011-01", "2018-06"));

        request.setName("张三");
        request.setTel("13800000000");
        request.setWorkExperiences(experiences);

        assertThat(request.getName()).isEqualTo("张三");
        assertThat(request.getTel()).isEqualTo("13800000000");
        assertThat(request.getWorkExperiences()).isSameAs(experiences);
    }

    @Test
    @DisplayName("报文里显式写 null 时归一成空列表，getter 永不返回 null")
    void nullWorkExperiencesBecomesEmptyList() {
        PersonRequest request = new PersonRequest();
        request.setWorkExperiences(null);

        assertThat(request.getWorkExperiences()).isNotNull().isEmpty();
    }
}
