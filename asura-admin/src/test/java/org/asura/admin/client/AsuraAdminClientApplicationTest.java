package org.asura.admin.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;

import de.codecentric.boot.admin.server.config.EnableAdminServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * 被监控端启动类。
 *
 * <p>两条都是"少一行就出隐蔽故障"的配置：
 * <ul>
 *   <li>不能带 {@code @EnableAdminServer}——带了之后 8159 上也是一个完整控制台，
 *       而它把 actuator 转发出来是没有任何鉴权的；</li>
 *   <li>必须排除 {@code UserDetailsServiceAutoConfiguration}——不排除会生成随机密码并打日志，
 *       让人以为被监控端需要登录。</li>
 * </ul>
 */
class AsuraAdminClientApplicationTest {

	@Test
	@DisplayName("没有 @EnableAdminServer：被监控端不该自己也是监控端")
	void isNotAnAdminServer() {
		assertThat(AsuraAdminClientApplication.class.getAnnotation(EnableAdminServer.class)).isNull();
		assertThat(AsuraAdminClientApplication.class.getAnnotation(SpringBootApplication.class)).isNotNull();
	}

	@Test
	@DisplayName("排除 UserDetailsServiceAutoConfiguration，避免「Using generated security password」")
	void excludesUserDetailsAutoConfiguration() {
		SpringBootApplication annotation = AsuraAdminClientApplication.class.getAnnotation(SpringBootApplication.class);

		assertThat(annotation.exclude()).containsExactly(UserDetailsServiceAutoConfiguration.class);
	}

	@Test
	@DisplayName("main 固定加 client profile，并把 args 原样交给 SpringApplication")
	void mainSetsClientProfile() {
		String[] args = {"--server.port=0"};

		try (MockedConstruction<SpringApplication> construction =
					 mockConstruction(SpringApplication.class, (mock, context) -> {
							// 构造参数是可变参数 Class<?>[]，只装一个入口类：传错类会静默启动成一个"什么都没有"的应用
							assertThat(context.arguments()).hasSize(1);
							assertThat((Class<?>[]) context.arguments().getFirst()).containsExactly(AsuraAdminClientApplication.class);
						})) {
			AsuraAdminClientApplication.main(args);

			assertThat(construction.constructed()).hasSize(1);
			SpringApplication application = construction.constructed().getFirst();
			verify(application).setAdditionalProfiles("client");
			verify(application).run(same(args));
		}
	}
}