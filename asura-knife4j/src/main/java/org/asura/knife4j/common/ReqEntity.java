package org.asura.knife4j.common;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.ArrayList;
import java.util.List;

public class ReqEntity {
    @Schema(description = "姓名",requiredMode = Schema.RequiredMode.REQUIRED)
    private String name;
    @Schema(description = "电话号码",example = "555",requiredMode = Schema.RequiredMode.REQUIRED)
    private String tel;

    private List<WorkExperience> workExperiences=new ArrayList<>();

    public List<WorkExperience> getWorkExperiences() {
        return workExperiences;
    }

    public void setWorkExperiences(List<WorkExperience> workExperiences) {
        this.workExperiences = workExperiences;
    }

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
}
