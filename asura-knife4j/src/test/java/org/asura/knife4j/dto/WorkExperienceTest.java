package org.asura.knife4j.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 嵌套模型。
 *
 * <p>它要同时被 JSON 反序列化（Jackson 用无参构造 + setter）和 {@code @ModelAttribute} 表单绑定
 * （Spring 同样走 setter）使用，所以两条路径都得有；只测全参构造器时，漏写 setter 也照样绿。
 */
class WorkExperienceTest {

    @Test
    @DisplayName("全参构造器四个字段都落到实例上")
    void allArgsConstructor() {
        WorkExperience experience = new WorkExperience("某某科技", "后端开发", "2011-01", "2018-06");

        assertThat(experience.getCompany()).isEqualTo("某某科技");
        assertThat(experience.getRole()).isEqualTo("后端开发");
        assertThat(experience.getStart()).isEqualTo("2011-01");
        assertThat(experience.getEnd()).isEqualTo("2018-06");
    }

    @Test
    @DisplayName("无参构造 + setter 能承载全部字段（Jackson / 表单绑定路径）")
    void noArgsConstructorWithSetters() {
        WorkExperience experience = new WorkExperience();
        experience.setCompany("某某科技");
        experience.setRole("后端开发");
        experience.setStart("2011-01");
        experience.setEnd("2018-06");

        assertThat(experience.getCompany()).isEqualTo("某某科技");
        assertThat(experience.getRole()).isEqualTo("后端开发");
        assertThat(experience.getStart()).isEqualTo("2011-01");
        assertThat(experience.getEnd()).isEqualTo("2018-06");
    }

    @Test
    @DisplayName("空实例字段全为 null，不抛异常")
    void emptyInstance() {
        WorkExperience experience = new WorkExperience();

        assertThat(experience.getCompany()).isNull();
        assertThat(experience.getRole()).isNull();
        assertThat(experience.getStart()).isNull();
        assertThat(experience.getEnd()).isNull();
    }
}