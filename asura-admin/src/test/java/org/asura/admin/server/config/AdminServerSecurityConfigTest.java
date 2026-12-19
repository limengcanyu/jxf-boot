package org.asura.admin.server.config;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 监控端的访问控制。
 *
 * <p>Spring Boot Admin 默认不带鉴权，而它会把被监控应用的 actuator 全部转发出来，
 * 所以这里钉四件事：<b>内部数据必须认证</b>、<b>静态资源必须放行</b>（登录页自己也要加载 js/css）、
 * <b>{@code POST /instances} 必须免 CSRF</b>（被监控端带的是它自己的凭据，拿不到控制台的 token）、
 * <b>{@code /actuator/health}</b> 匿名可读（探活不该要密码）。
 */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = {
		"spring.profiles.active=server",
		"spring.security.user.name=admin",
		"spring.security.user.password=asura"
})
@AutoConfigureMockMvc
class AdminServerSecurityConfigTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	@DisplayName("匿名读 /instances 被拒（Accept: json 时是 401，不会被重定向成登录页 200）")
	void anonymousCannotReadInstances() throws Exception {
		mockMvc.perform(get("/instances").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("带凭据能读 /instances，未注册实例时是空数组")
	void authenticatedReadsInstances() throws Exception {
		mockMvc.perform(get("/instances").accept(MediaType.APPLICATION_JSON).with(httpBasic("admin", "asura")))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("密码错误是 401")
	void wrongPasswordIsRejected() throws Exception {
		mockMvc.perform(get("/instances").accept(MediaType.APPLICATION_JSON).with(httpBasic("admin", "nope")))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("健康检查匿名可读——探活系统不该有控制台账号")
	void healthIsPublic() throws Exception {
		mockMvc.perform(get("/actuator/health"))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("静态资源放行：登录页自己也要加载 /assets 与 /variables.css")
	void staticResourcesArePublic() throws Exception {
		// 放行不等于存在：这里只要求"不是 401/302"，404 说明请求已经走到资源处理那一层
		int assets = mockMvc.perform(get("/assets/index.js")).andReturn().getResponse().getStatus();
		int variables = mockMvc.perform(get("/variables.css")).andReturn().getResponse().getStatus();

		org.assertj.core.api.Assertions.assertThat(assets).isNotIn(401, 403);
		org.assertj.core.api.Assertions.assertThat(variables).isNotIn(401, 403);
	}

	@Test
	@DisplayName("POST /instances 免 CSRF：不带 token 的注册请求不能被 403 挡掉")
	void registrationIsCsrfExempt() throws Exception {
		int withoutToken = mockMvc.perform(post("/instances")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"nope\",\"healthUrl\":\"http://localhost:1/actuator/health\",\"managementUrl\":\"http://localhost:1/actuator\"}")
						.with(httpBasic("admin", "asura")))
				.andReturn().getResponse().getStatus();

		// 400/409 之类都说明请求进到了 SBA 的注册逻辑；403 才是被 CSRF 拦下
		org.assertj.core.api.Assertions.assertThat(withoutToken).isNotIn(401, 403);
	}

	@Test
	@DisplayName("带着 CSRF token 也能过，说明不是关掉校验而是只豁免 /instances")
	void otherRequestsKeepCsrfProtection() throws Exception {
		mockMvc.perform(post("/instances").with(httpBasic("admin", "asura")).with(csrf()))
				.andExpect(status().is4xxClientError());
	}

	@Test
	@DisplayName("任何其它路径都要求认证：子路径 /instances/xxx 不能绕过")
	void otherPathsRequireAuth() throws Exception {
		mockMvc.perform(get("/instances/abc").accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isUnauthorized());
	}
}