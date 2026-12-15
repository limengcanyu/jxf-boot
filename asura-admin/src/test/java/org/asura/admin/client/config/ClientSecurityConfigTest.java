package org.asura.admin.client.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 被监控端"全部放行"的那条 filter chain。
 *
 * <p>这条链看起来是"把安全关掉了"，实际是整个示例里最容易出错的一处：pom 里的
 * {@code spring-boot-starter-security} 是给监控端用的，但两个 jar 共享 classpath，
 * 被监控端会被套上默认登录页。后果不是 401 那么明显——注册能成功、状态显示 UP，
 * 但监控端只看到 {@code health} 一个端点，因为 {@code /actuator} 索引是 401。
 *
 * <p>所以这里钉的不是"接口能访问"，而是"**未认证**就能访问 /actuator"，
 * 以及 CSRF 被显式关掉（否则被监控端的 POST 全要 token）。
 */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = {
		"spring.profiles.active=client",
		// 单测里不起监控端：不关掉的话每次上下文启动都会去连 8158 并打一堆连接失败日志
		"spring.boot.admin.client.enabled=false"
})
@AutoConfigureMockMvc
class ClientSecurityConfigTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	@DisplayName("匿名访问业务接口返回 200，没有登录页")
	void apiIsPermitted() throws Exception {
		mockMvc.perform(get("/api/hello/rock"))
				.andExpect(status().isOk())
				.andExpect(content().string(org.hamcrest.Matchers.containsString("hello from asura-admin client")));
	}

	@Test
	@DisplayName("匿名访问 /actuator/metrics 是 200——这条错了监控端就只能看到 health")
	void actuatorIsPermitted() throws Exception {
		mockMvc.perform(get("/actuator/metrics"))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("CSRF 被关掉：没有 token 的 POST 不会 403")
	void csrfIsDisabled() throws Exception {
		mockMvc.perform(post("/api/hello/rock"))
				.andExpect(status().isMethodNotAllowed());
	}

	@Test
	@DisplayName("被监控端自己不提供 /instances，返回 404 而不是跳登录")
	void isNotAnAdminServer() throws Exception {
		mockMvc.perform(get("/instances"))
				.andExpect(status().isNotFound());
	}
}