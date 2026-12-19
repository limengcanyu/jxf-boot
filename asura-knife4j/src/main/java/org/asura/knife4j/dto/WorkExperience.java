package org.asura.knife4j.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 工作经历，作为 {@link PersonRequest} 的嵌套数组元素，用来演示 OpenAPI 里数组项模型怎么展开。
 */
@Schema(description = "工作经历")
public class WorkExperience {

    @Schema(description = "公司名称", example = "某某科技", requiredMode = Schema.RequiredMode.REQUIRED)
    private String company;

    @Schema(description = "职位", example = "后端开发")
    private String role;

    @Schema(description = "开始时间", example = "2011-01")
    private String start;

    @Schema(description = "结束时间", example = "2018-06")
    private String end;

    public WorkExperience() {
    }

    public WorkExperience(String company, String role, String start, String end) {
        this.company = company;
        this.role = role;
        this.start = start;
        this.end = end;
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getStart() {
        return start;
    }

    public void setStart(String start) {
        this.start = start;
    }

    public String getEnd() {
        return end;
    }

    public void setEnd(String end) {
        this.end = end;
    }
}