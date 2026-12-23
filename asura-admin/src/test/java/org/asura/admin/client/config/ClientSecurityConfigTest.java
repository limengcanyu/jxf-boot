package org.asura.admin.client.config;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 被监控端的鉴权链。
 *
 * <p>早先这里是"全部放行"，理由听起来很合理：监控端要读 {@code /actuator}，放行了才能探测到
 * {@code info}/{@code metrics}/{@code loggers}，否则 SBA 只能看到 health。代价没写在明面上——
 * actuator 不只是读：实测匿名 {@code POST /actuator/loggers/org.asura} 返回 204，
 * 被监控应用的日志级别真的从 INFO 变成了 DEBUG；{@code show-details: always} 的 health
 * 还带着磁盘路径。所以这里钉的是"**未认证一律 401**"，包括写操作。
 */
@SpringBootTest(webEnvironment = WebEnvironment.MOCK, properties = {
		"spring.profiles.active=client",
		// 单测里不起监控端：不关掉的话每次上下文启动都会去连 8158 并打一堆连接失败日志
		"spring.boot.admin.client.enabled=false",
		"spring.security.user.name=admin",
		"spring.security.user.password=asura"
})
@AutoConfigureMockMvc
class ClientSecurityConfigTest {

	@Autowired
	private MockMvc mockMvc;

	@Test
	@DisplayName("匿名读 /actuator/loggers 是 401：内部结构不再对端口上任何人开放")
	void actuatorRequiresAuth() throws Exception {
		mockMvc.perform(get("/actuator/loggers"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("匿名改日志级别是 401——早先这条返回 204，等于谁都能改线上应用的日志")
	void anonymousCannotWriteLoggers() throws Exception {
		mockMvc.perform(post("/actuator/loggers/org.asura")
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"configuredLevel\":\"DEBUG\"}"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	@DisplayName("带凭据能读 /actuator/metrics：监控端就是靠它把端点探出来的")
	void actuatorIsReadableWithCredentials() throws Exception {
		mockMvc.perform(get("/actuator/metrics").with(httpBasic("admin", "asura")))
				.andExpect(status().isOk());
	}

	@Test
	@DisplayName("业务接口同样要凭据：匿名 401，带凭据才拿到问候语")
	void apiRequiresAuthToo() throws Exception {
		mockMvc.perform(get("/api/hello/rock"))
				.andExpect(status().isUnauthorized());

		mockMvc.perform(get("/api/hello/rock").with(httpBasic("admin", "asura")))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("hello from asura-admin client")));
	}

	@Test
	@DisplayName("被监控端自己不提供 /instances：带凭据访问是 404，而不是跳登录页")
	void isNotAnAdminServer() throws Exception {
		mockMvc.perform(get("/instances").with(httpBasic("admin", "asura")))
				.andExpect(status().isNotFound());
	}
}
