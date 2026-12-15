package org.asura.monitor.dto;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 响应 DTO 的形态。
 *
 * <p>{@code UserInfoDTO} 曾经带 {@code password} 字段（值就是 {@code 123456}），
 * 一个讲"别把系统过度暴露"的模块反过来把密码暴露了。这里用反射钉死字段集合，
 * 防止以后有人"顺手"加回去。
 */
class MonitorRecordsTest {

	@Test
	@DisplayName("UserInfoDTO 只有 recordId 与 username 两个字段")
	void userInfoHasNoPassword() {
		assertThat(UserInfoDTO.class.getRecordComponents())
				.extracting(java.lang.reflect.RecordComponent::getName)
				.containsExactly("recordId", "username");
		assertThat(new UserInfoDTO(1L, "rock").username()).isEqualTo("rock");
	}

	@Test
	@DisplayName("CompanyInfoDTO 三个字段按声明顺序")
	void companyInfoShape() {
		CompanyInfoDTO company = new CompanyInfoDTO(1L, "C00001", "公司C00001");

		assertThat(company.recordId()).isEqualTo(1L);
		assertThat(company.companyId()).isEqualTo("C00001");
		assertThat(company.companyName()).isEqualTo("公司C00001");
	}
}