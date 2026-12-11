package org.asura.knife4j.dto;

import java.util.ArrayList;
import java.util.List;

import jakarta.validation.constraints.NotBlank;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 演示用的请求体 / 表单对象，同时承载 {@code @Schema} 的三种常用写法。
 *
 * <p>用 class 而不是 record：它要同时支持 {@code @RequestBody}（JSON）和 {@code @ModelAttribute}（表单），
 * 后者需要无参构造器 + setter。
 */
@Schema(description = "人员信息")
public class PersonRequest {

    @Schema(description = "姓名", example = "张三", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "不能为空")
    private String name;

    @Schema(description = "手机号", example = "13800000000", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "不能为空")
    private String tel;

    @ArraySchema(arraySchema = @Schema(description = "工作经历"),
            schema = @Schema(implementation = WorkExperience.class))
    private List<WorkExperience> workExperiences = new ArrayList<>();

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getTel() {
        return tel;
    }

    public void setTel(String tel) {
        this.tel = tel;
    }

    public List<WorkExperience> getWorkExperiences() {
        return workExperiences;
    }

    public void setWorkExperiences(List<WorkExperience> workExperiences) {
        this.workExperiences = workExperiences;
    }
}